package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportParse;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The TDS code, TAN and PAN of a vendor (payable) or customer (receivable), as effective-dated TDSPARTY records: this is the "TDS code on the vendor import" of the migration
 * specification. The partner master (BUSINESS_PARTNER) has no TDS fields; they live here, where the TDS engine reads them. The TDS code must already exist (importer TDSCODE),
 * an unsigned code is accepted with a warning because the engine will refuse it until signed. Nothing is defaulted: a row without a code is rejected.
 */
@Component
public class TdsPartyImporter implements ImportHandler {
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_.\\-]{1,30}");
    private final RecordStores stores;
    private final AuditLog audit;
    private final Clock clock;
    private final OrgDirectory org;
    private final MasterDataDirectory md;

    public TdsPartyImporter(RecordStores stores, AuditLog audit, Clock clock, OrgDirectory org, MasterDataDirectory md) {
        this.stores = stores;
        this.audit = audit;
        this.clock = clock;
        this.org = org;
        this.md = md;
    }

    @Override public String code() { return "TDS_PARTY"; }

    @Override public String module() { return "fi"; }

    @Override public String title() { return "TDS code, TAN and PAN of vendors and customers"; }

    @Override public String description() {
        return "One row per party, direction and validity start: which TDS code applies to a vendor's payments (PAYABLE) or a customer's receipts (RECEIVABLE), with the TAN and PAN. "
                + "The party is a business-partner number or the legacy id used in the BUSINESS_PARTNER import. The TDS code must exist (import TDSCODE first). TAN and PAN are checked for shape only. "
                + "Roll back switches the loaded assignments off.";
    }

    @Override public int order() { return 46; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("key", "Key", "Your identifier for this assignment, 1-30 characters A-Z a-z 0-9 _ . -", "TP-0001"),
                ImportColumn.req("companyCode", "Company code", "A company code set up in the organisation structure", "C100"),
                ImportColumn.req("party", "Party", "Business partner number, or the legacy id used in the BUSINESS_PARTNER import", "VEND-0001"),
                ImportColumn.req("direction", "Direction", "PAYABLE (vendor) or RECEIVABLE (customer)", "PAYABLE"),
                ImportColumn.req("tdsCode", "TDS code", "A code of the signed TDS table", "EXAMPLE-CODE"),
                ImportColumn.req("validFrom", "Valid from", "YYYY-MM-DD", "2026-04-01"),
                ImportColumn.opt("validTo", "Valid to", "YYYY-MM-DD; empty = open", ""),
                ImportColumn.opt("tan", "TAN", "10 characters: 4 letters, 5 digits, 1 letter (for a customer: the customer's TAN)", ""),
                ImportColumn.opt("pan", "PAN", "10 characters: 5 letters, 4 digits, 1 letter", ""),
                ImportColumn.opt("panAvailable", "PAN furnished", "true or false (payable side); empty = true when a PAN is given", ""));
    }

    @Override public List<String> keyColumns() { return List.of("key"); }

    @Override public String permission() { return FiTds.P_PARTY_IMPORT; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    private RecordStore store() { return stores.of("fi"); }

    private String partner(ImportContext cx, ImportRow r) { return cx.resolve("BUSINESS_PARTNER", r.get("party")).orElse(r.get("party")); }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> inFile = new HashSet<>();
        for (ImportRow r : rows) {
            String k = r.get("key");
            if (!KEY.matcher(k).matches()) r.error("Key must be 1-30 characters of letters, digits, _ . -.");
            else if (!inFile.add(k)) r.error("Key " + k + " appears twice in the file.");
            else if (store().find("ref." + FiTds.TDSPARTY, k).isPresent()) r.error("An assignment with key " + k + " already exists; this importer only adds.");
            if (org.companyCurrency(r.get("companyCode")).isEmpty()) r.error("Company code " + r.get("companyCode") + " does not exist or is inactive in the organisation structure.");
            if (!md.businessPartnerExists(partner(cx, r))) r.error("Party " + r.get("party") + " is not a business partner (and was not imported by BUSINESS_PARTNER in a committed batch).");
            String dir = r.get("direction");
            if (!dir.equals(FiTds.PAYABLE) && !dir.equals(FiTds.RECEIVABLE)) r.error("Direction must be PAYABLE or RECEIVABLE.");
            else if (!md.businessPartnerHasRole(partner(cx, r), dir.equals(FiTds.PAYABLE) ? "VENDOR" : "CUSTOMER") && md.businessPartnerExists(partner(cx, r)))
                r.warning("The party does not have the " + (dir.equals(FiTds.PAYABLE) ? "VENDOR" : "CUSTOMER") + " role.");
            Doc code = store().find("ref." + FiTds.TDSCODE, r.get("tdsCode")).orElse(null);
            if (code == null) r.error("TDS code " + r.get("tdsCode") + " does not exist: import the TDSCODE table first.");
            else {
                if (!"ACTIVE".equals(code.status())) r.error("TDS code " + r.get("tdsCode") + " is switched off.");
                if (Boolean.TRUE.equals(code.data().get("doNotUse"))) r.error("TDS code " + r.get("tdsCode") + " is marked do-not-use (A-723): it cannot be assigned to a party until the CA's written decision clears the mark.");
                if (code.data().get("signOffName") == null) r.warning("TDS code " + r.get("tdsCode") + " is not signed off: the engine will refuse it until it is.");
            }
            LocalDate from = null;
            try { from = ImportParse.dateBetween(r.get("validFrom"), LocalDate.of(1990, 1, 1), LocalDate.of(2100, 12, 31)); } catch (IllegalArgumentException e) { r.error("Valid from: " + e.getMessage()); }
            if (r.opt("validTo") != null) {
                try { LocalDate to = ImportParse.date(r.get("validTo")); if (from != null && to.isBefore(from)) r.error("Valid to is before valid from."); }
                catch (IllegalArgumentException e) { r.error("Valid to: " + e.getMessage()); }
            }
            if (r.opt("tan") != null) { String p = IdentifierChecks.tanProblem(r.get("tan")); if (p != null) r.error("TAN: " + p); }
            if (r.opt("pan") != null) { String p = IdentifierChecks.panProblem(r.get("pan")); if (p != null) r.error("PAN: " + p); }
            String pa = r.opt("panAvailable");
            if (pa != null && !pa.equals("true") && !pa.equals("false")) r.error("PAN furnished must be true or false.");
            if (dir.equals(FiTds.PAYABLE) && r.opt("pan") == null && !"false".equals(pa)) r.warning("No PAN given for a payable party: the engine will withhold at the higher rate (fi.tds.higher_rate_no_pan_bp) and raise an exception for Finance until a valid PAN is on the vendor (A-720).");
            if (pa != null && pa.equals("true") && r.opt("pan") == null) r.error("PAN furnished is true but no PAN is given.");
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("companyCode", r.get("companyCode"));
            data.put("party", partner(cx, r));
            data.put("direction", r.get("direction"));
            data.put("tdsCode", r.get("tdsCode"));
            data.put("validFrom", r.get("validFrom"));
            if (r.opt("validTo") != null) data.put("validTo", r.get("validTo"));
            if (r.opt("tan") != null) data.put("tan", r.get("tan"));
            if (r.opt("pan") != null) data.put("pan", r.get("pan"));
            data.put("panAvailable", r.opt("panAvailable") != null ? Boolean.parseBoolean(r.get("panAvailable")) : r.opt("pan") != null);
            Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
            String user = cx.user().username();
            store().insert(new Doc(0, "ref." + FiTds.TDSPARTY, r.get("key"), null, "ACTIVE", null, null, null, 0, data, user, at, user, at, 0));
            audit.record(AuditEvent.of(user, "fi", "REFERENCE_CREATED", "ref." + FiTds.TDSPARTY, r.get("key")).withDetail("imported by the TDS_PARTY importer (batch " + cx.batchId() + ")"));
            r.ref(r.get("key"));
        }
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow c : rows) {
            Doc d = store().findForUpdate("ref." + FiTds.TDSPARTY, c.ref()).orElse(null);
            if (d == null || "INACTIVE".equals(d.status())) continue;
            Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
            store().update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), "INACTIVE", d.partnerId(), d.docDate(), d.currency(), d.amount(), d.data(), d.createdBy(), d.createdAt(), cx.user().username(), at, d.version()));
            audit.record(AuditEvent.of(cx.user().username(), "fi", "REFERENCE_UPDATED", d.kind(), d.number()).withDetail("switched off by rollback of import batch " + cx.batchId()));
        }
    }
}
