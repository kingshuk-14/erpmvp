package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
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
 * Loads the TDS rate table (reference kind TDSCODE) from a CSV that the customer's chartered accountant has signed. NOTHING is loaded automatically and no value ships with the product:
 * the file is a customer-signed configuration (see ops/seed/tds/README.md). A row without sign-off name and date is accepted (it is stored) but the engine refuses to use it until both are entered in the
 * Admin Console; a row with only one of the two is rejected. The importer only ADDS codes: a code that exists is never changed here (change it in the Admin Console, which audits it).
 */
@Component
public class TdsCodeImporter implements ImportHandler {
    private static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9_\\-]{0,19}");
    private static final Pattern WHOLE = Pattern.compile("[0-9]{1,18}");
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_.\\-]{1,20}");
    private final RecordStores stores;
    private final AuditLog audit;
    private final Clock clock;

    public TdsCodeImporter(RecordStores stores, AuditLog audit, Clock clock) {
        this.stores = stores;
        this.audit = audit;
        this.clock = clock;
    }

    @Override public String code() { return "TDSCODE"; }

    @Override public String module() { return "fi"; }

    @Override public String title() { return "TDS codes (signed rate table)"; }

    @Override public String description() {
        return "Adds rows of the TDS rate table (reference kind TDSCODE) from a file your chartered accountant has signed. Nothing ships with the product and nothing is loaded automatically. Amounts here are MINOR units (paise), "
                + "rates are basis points, the section reference is text exactly as signed. Leave the sign-off name and date empty to load an unsigned row: the engine will refuse it until both are entered in the Admin Console. "
                + "Existing codes are never changed by this importer. Roll back switches the loaded codes off.";
    }

    @Override public int order() { return 45; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("code", "Code", "Your identifier, 1-20 characters A-Z, 0-9, _ and -", "EXAMPLE-CODE"),
                ImportColumn.opt("name", "Nature of payment", "Free text", "Example nature of payment"),
                ImportColumn.req("itAct2025Ref", "Section reference", "Opaque text exactly as signed (never parsed into numbers)", "SECTION-REFERENCE-TEXT"),
                ImportColumn.opt("legacySection1961", "Earlier-Act section (display)", "Display text only", ""),
                ImportColumn.opt("natureCode", "Nature code", "Text", ""),
                ImportColumn.opt("formRef", "Certificate form label (display)", "Display text only", ""),
                ImportColumn.req("rateBp", "Rate (basis points)", "Whole number; 1% = 100", "0"),
                ImportColumn.req("thresholdSingleMinor", "Single-payment threshold (minor units)", "Whole number; 0 = none", "0"),
                ImportColumn.req("thresholdAggregateMinor", "Annual aggregate threshold (minor units)", "Whole number; 0 = none", "0"),
                ImportColumn.req("thresholdBasis", "Threshold basis", "SINGLE_OR_AGGREGATE, AGGREGATE or ANY", "ANY"),
                ImportColumn.req("baseRule", "Base rule", "EX_GST or GROSS", "GROSS"),
                ImportColumn.req("effectiveFrom", "Effective from", "YYYY-MM-DD", "2026-04-01"),
                ImportColumn.opt("effectiveTo", "Effective to", "YYYY-MM-DD; empty = open", ""),
                ImportColumn.opt("companyCode", "Company code", "Empty = all companies", ""),
                ImportColumn.opt("tdsPayableAccountKey", "Payable account key", "Value of 'Tax code' in Account determination for the TDS payable account; empty = the code", ""),
                ImportColumn.opt("tdsReceivableAccountKey", "Receivable account key", "Value of 'Tax code' in Account determination for the TDS receivable account; empty = the code", ""),
                ImportColumn.opt("signOffName", "Signed off by", "Name of the chartered accountant who signed the table; empty = not signed", ""),
                ImportColumn.opt("signOffDate", "Signed off on", "YYYY-MM-DD; required if the name is given", ""),
                ImportColumn.opt("doNotUse", "Do not use", "true marks the code do-not-use (the engine refuses it and it cannot be assigned to a party); empty or false = usable", ""));
    }

    @Override public List<String> keyColumns() { return List.of("code"); }

    @Override public String permission() { return FiTds.P_CODE_IMPORT; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    private RecordStore store() { return stores.of("fi"); }

    private static boolean date(String s) {
        try { LocalDate.parse(s); return true; } catch (RuntimeException e) { return false; }
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> inFile = new HashSet<>();
        for (ImportRow r : rows) {
            String code = r.get("code");
            if (!CODE.matcher(code).matches()) r.error("Code must be 1-20 characters: A-Z, 0-9, _ and -.");
            else if (!inFile.add(code)) r.error("Code " + code + " appears twice in the file.");
            else if (store().find("ref." + FiTds.TDSCODE, code).isPresent()) r.error("TDS code " + code + " already exists; this importer only adds. Change a code in the Admin Console (it is audited there).");
            for (String n : new String[] {"rateBp", "thresholdSingleMinor", "thresholdAggregateMinor"}) if (!WHOLE.matcher(r.get(n)).matches()) r.error(n + " must be a whole number (0 or more).");
            if (!List.of(FiTds.BASIS_SINGLE_OR_AGGREGATE, FiTds.BASIS_AGGREGATE, FiTds.BASIS_ANY).contains(r.get("thresholdBasis"))) r.error("thresholdBasis must be SINGLE_OR_AGGREGATE, AGGREGATE or ANY.");
            if (!List.of(FiTds.BASE_EX_GST, FiTds.BASE_GROSS).contains(r.get("baseRule"))) r.error("baseRule must be EX_GST or GROSS.");
            if (!date(r.get("effectiveFrom"))) r.error("effectiveFrom must be a date (YYYY-MM-DD).");
            else if (r.opt("effectiveTo") != null && (!date(r.get("effectiveTo")) || r.get("effectiveTo").compareTo(r.get("effectiveFrom")) < 0)) r.error("effectiveTo must be a date on or after effectiveFrom.");
            if (r.get("itAct2025Ref").isEmpty()) r.error("The section reference is required (text, exactly as signed).");
            for (String k : new String[] {"tdsPayableAccountKey", "tdsReceivableAccountKey"}) if (r.opt(k) != null && !KEY.matcher(r.get(k)).matches()) r.error(k + " must be 1-20 characters of letters, digits, _ . -.");
            if ((r.opt("signOffName") == null) != (r.opt("signOffDate") == null)) r.error("Sign-off name and date must both be given or both be empty.");
            else if (r.opt("signOffDate") != null && !date(r.get("signOffDate"))) r.error("signOffDate must be a date (YYYY-MM-DD).");
            if (r.opt("doNotUse") != null && !r.get("doNotUse").equals("true") && !r.get("doNotUse").equals("false")) r.error("doNotUse must be true or false.");
            if (r.opt("signOffName") == null) r.warning("Not signed off: the engine will refuse this code until a chartered accountant's sign-off name and date are entered.");
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            Map<String, Object> data = new LinkedHashMap<>();
            for (String k : new String[] {"name", "itAct2025Ref", "legacySection1961", "natureCode", "formRef", "thresholdBasis", "baseRule", "effectiveFrom", "effectiveTo", "companyCode", "tdsPayableAccountKey", "tdsReceivableAccountKey", "signOffName", "signOffDate"})
                if (r.opt(k) != null) data.put(k, r.get(k));
            for (String k : new String[] {"rateBp", "thresholdSingleMinor", "thresholdAggregateMinor"}) data.put(k, Long.parseLong(r.get(k)));
            if (r.opt("doNotUse") != null) data.put("doNotUse", Boolean.parseBoolean(r.get("doNotUse")));
            Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
            String user = cx.user().username();
            store().insert(new Doc(0, "ref." + FiTds.TDSCODE, r.get("code"), null, "ACTIVE", null, null, null, 0, data, user, at, user, at, 0));
            audit.record(AuditEvent.of(user, "fi", "REFERENCE_CREATED", "ref." + FiTds.TDSCODE, r.get("code")).withDetail("imported by the TDSCODE importer (batch " + cx.batchId() + ")" + (r.opt("signOffName") == null ? "; NOT signed off" : "")));
            r.ref(r.get("code"));
        }
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow c : rows) {
            Doc d = store().findForUpdate("ref." + FiTds.TDSCODE, c.ref()).orElse(null);
            if (d == null || "INACTIVE".equals(d.status())) continue;
            Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
            store().update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), "INACTIVE", d.partnerId(), d.docDate(), d.currency(), d.amount(), d.data(), d.createdBy(), d.createdAt(), cx.user().username(), at, d.version()));
            audit.record(AuditEvent.of(cx.user().username(), "fi", "REFERENCE_UPDATED", d.kind(), d.number()).withDetail("switched off by rollback of import batch " + cx.batchId()));
        }
    }
}
