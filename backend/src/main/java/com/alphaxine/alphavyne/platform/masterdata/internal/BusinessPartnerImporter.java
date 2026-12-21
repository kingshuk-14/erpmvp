package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataPermissions;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Component;

/** Customers, vendors, employees-as-partners and banks. The legacy id is the idempotency key and the handle other importers use to refer to the partner. */
@Component
public class BusinessPartnerImporter implements ImportHandler {
    private final MasterDataService service;

    public BusinessPartnerImporter(MasterDataService service) { this.service = service; }

    @Override public String code() { return "BUSINESS_PARTNER"; }

    @Override public String module() { return "masterdata"; }

    @Override public String title() { return "Business partners (customers, vendors)"; }

    @Override public String description() {
        return "One row per partner. Open items and other importers can refer to a partner by its legacy id. A partner that already has the same name gets a warning (it is not blocked: check for duplicates). "
                + "Rolling a batch back switches the partners off; their numbers stay used.";
    }

    @Override public int order() { return 20; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("legacyId", "Legacy id", "The partner's number in the old system (unique, stable)", "CUST-0001"),
                ImportColumn.req("kind", "Kind", "ORGANISATION or PERSON", "ORGANISATION"),
                ImportColumn.req("name", "Name", "Legal or display name (fictional in demo data)", "Acme Traders (demo)"),
                ImportColumn.req("roles", "Roles", "CUSTOMER, VENDOR, EMPLOYEE, BANK separated by |", "CUSTOMER|VENDOR"),
                ImportColumn.opt("taxId", "Tax id", "Tax registration number as it appears on documents (up to 30 characters)", ""),
                ImportColumn.opt("gstin", "GSTIN", "Optional. 15 characters, checked for shape and check character; stored as the tax id when the tax id column is empty (no state or entity list is applied)", ""),
                ImportColumn.opt("pan", "PAN", "Optional. Checked for shape, and against the PAN inside the GSTIN if both are given. Not stored on the partner: the TDS_PARTY importer takes the PAN and TAN of a vendor or customer", ""),
                ImportColumn.opt("country", "Country", "Two-letter ISO code", "IN"),
                ImportColumn.opt("email", "Email", "Business email", "accounts@acme.example"),
                ImportColumn.opt("phone", "Phone", "Business phone", ""),
                ImportColumn.opt("city", "City", "City", "Kolkata"),
                ImportColumn.opt("address", "Address", "Address", ""));
    }

    @Override public List<String> keyColumns() { return List.of("legacyId"); }

    @Override public String permission() { return MasterDataPermissions.IMPORT_RUN; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    private static MasterDataService.PartnerRequest request(ImportRow r) {
        List<String> roles = r.get("roles").isEmpty() ? List.of() : Arrays.stream(r.get("roles").split("\\|")).map(String::trim).filter(x -> !x.isEmpty()).toList();
        return new MasterDataService.PartnerRequest(r.get("kind").toUpperCase(java.util.Locale.ROOT), r.get("name"), r.opt("taxId") != null ? r.opt("taxId") : r.opt("gstin"), r.opt("country"), r.opt("email"), r.opt("phone"), r.opt("city"), r.opt("address"), roles, null, null);
    }

    private static void identifiers(ImportRow r) {
        String g = r.opt("gstin"), pan = r.opt("pan"), tax = r.opt("taxId");
        if (g != null) {
            String p = IdentifierChecks.gstinProblem(g);
            if (p != null) r.error("GSTIN: " + p);
            else if (tax != null && !tax.equals(g)) r.error("Tax id and GSTIN are both given and differ; give one.");
            else if (pan != null && IdentifierChecks.panProblem(pan) == null && !IdentifierChecks.panOfGstin(g).equals(pan)) r.error("PAN " + pan + " is not the PAN inside the GSTIN (" + IdentifierChecks.panOfGstin(g) + ").");
        }
        if (pan != null) { String p = IdentifierChecks.panProblem(pan); if (p != null) r.error("PAN: " + p); }
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            identifiers(r);
            try { service.checkPartner(request(r), null); }
            catch (PlatformException e) { e.errors().forEach(r::error); continue; }
            for (BusinessPartner p : service.partners(r.get("name"), null, 5)) {
                if (p.name().equalsIgnoreCase(r.get("name").trim())) { r.warning("A partner named '" + p.name() + "' already exists (" + p.number() + "): check that this is not a duplicate."); break; }
            }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) r.ref(service.createPartner(request(r), cx.user().username()).number());
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow c : rows) {
            BusinessPartner p = service.partner(c.ref());
            service.updatePartner(c.ref(), new MasterDataService.PartnerRequest(p.kind(), p.name(), p.taxId(), p.country(), p.email(), p.phone(), p.city(), p.address(), List.copyOf(p.roles()), false, null), cx.user().username());
        }
    }
}
