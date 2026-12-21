package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.InvoiceTaxSplit;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.api.TdsApi;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.store.TdsPositionStore;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * TDS receivable (WP-02): when a customer pays an invoice short by an amount that matches a withholding deduction, the invoice is cleared in full and the deduction is booked as an asset
 * against the government. Everything here runs inside the transaction of the cash application (the receipt document transition) and posts only through {@link PostingApi}.
 *
 * <p>Posting shape. The receipt was already posted as Dr Bank / Cr AR (event CUSTOMER_RECEIPT, one open credit item). For each invoice with a deduction this service posts ONE more document
 * through event TDS_RECEIVABLE_BOOK: Dr TDS receivable / Cr AR (one open credit item per invoice). The invoices, the receipt item and the TDS items are then cleared together and net to zero.
 * Together the documents equal the three lines of the specification (Dr Bank applied, Dr TDS receivable, Cr AR residual). Deviation (docs/DECISIONS.md): the amount booked is the ACTUAL shortfall
 * (what the customer withheld), checked against the expected deduction within tolerance; booking the expected amount would not balance whenever the two differ by the tolerance. The expected amount
 * and the variance are kept on each entry.
 *
 * <p>Fail closed: a shortfall outside tolerance, an unknown tax split, ambiguous codes or an unsigned code write nothing off and clear nothing extra: the receipt applies as before (the residual stays
 * open) and a TDSEXC exception with both numbers goes to Finance. There is no automatic write-off anywhere; the setting that would allow it exists only to be refused.
 */
@Service
public class TdsReceivableService {
    public static final String SOURCE_TYPE = "TDSENTRY";
    private final TdsService tds;
    private final RecordStores stores;
    private final PostingApi posting;
    private final SubledgerService subledger;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final List<InvoiceTaxSplit> splits;
    private final AuditLog audit;
    private final Clock clock;

    public TdsReceivableService(TdsService tds, RecordStores stores, PostingApi posting, SubledgerService subledger, NumberingApi numbering, ConfigApi config, List<InvoiceTaxSplit> splits, AuditLog audit, Clock clock) {
        this.tds = tds;
        this.stores = stores;
        this.posting = posting;
        this.subledger = subledger;
        this.numbering = numbering;
        this.config = config;
        this.splits = splits;
        this.audit = audit;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("fi"); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    /** What the cash application must do after this service ran. */
    public record Plan(List<Long> tdsItemIds, List<String> entries, List<String> fiDocuments, long deductedMinor, String exception, String note, Map<String, Object> position) {
        public Plan(List<Long> ids, List<String> entries, List<String> fis, long deducted, String exception, String note) { this(ids, entries, fis, deducted, exception, note, Map.of()); }
        public boolean deducted() { return !tdsItemIds.isEmpty(); }
    }

    boolean enabled(String company) { return config.bool(FiTds.CFG_ENABLED, company); }

    /** The setting that would switch on automatic write-off exists only to be refused: if anybody turns it on, TDS handling stops with a clear message. */
    void refuseAutoWriteoff(String company) {
        if (config.bool(FiTds.CFG_AUTO_WRITEOFF, company))
            throw new PlatformException.Conflict("Setting " + FiTds.CFG_AUTO_WRITEOFF + " is ON. Automatic write-off of a short payment is not supported and the setting must stay false; set it back to false in Admin Console, Configuration items.");
    }

    private long tolerance(String company, long residualSum) {
        long abs = config.number(FiTds.CFG_TOL_MINOR, company), bp = config.number(FiTds.CFG_TOL_BP, company);
        long rel = BigDecimal.valueOf(residualSum).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10000L), 0, RoundingMode.CEILING).longValueExact();
        return Math.max(abs, rel);
    }

    // ---- the cash application ------------------------------------------------------------------------------------------------------------

    /**
     * Called by the cash application after it chose the invoices and BEFORE it clears. Returns null when TDS is switched off for the company (the cash application then behaves exactly as before,
     * byte for byte). Otherwise decides, posts the TDS documents if the shortfall matches and returns the open items to clear together with the receipt and the invoices.
     */
    public Plan onApply(Doc receipt, String company, String customer, List<OpenItem> chosen, long payResidual, Principal by) {
        if (!enabled(company)) return null;
        refuseAutoWriteoff(company);
        LocalDate date = receipt.docDate();
        if (date == null) throw new PlatformException.Invalid("The receipt " + receipt.number() + " has no date.");
        if (chosen.stream().anyMatch(i -> i.residualTxn() <= 0)) return new Plan(List.of(), List.of(), List.of(), 0, null, "TDS is not evaluated when a credit item is cleared in the same application.");
        long sumRes = chosen.stream().mapToLong(OpenItem::residualTxn).sum();
        long shortfall = sumRes - payResidual;

        List<TdsApi.Line> lines = new ArrayList<>();
        for (OpenItem i : chosen) {
            var split = splits.stream().map(s -> s.find(company, FiTds.RECEIVABLE, i.entryNumber())).filter(java.util.Optional::isPresent).map(java.util.Optional::get).findFirst();
            long taxRem = split.map(sp -> BigDecimal.valueOf(sp.taxMinor()).multiply(BigDecimal.valueOf(i.residualTxn())).divide(BigDecimal.valueOf(i.amountTxn()), 0, RoundingMode.DOWN).longValueExact()).orElse(0L);
            lines.add(new TdsApi.Line(i.entryNumber(), i.residualTxn(), Math.min(taxRem, i.residualTxn()), split.isPresent()));
        }
        TdsService.Locked lk = tds.computeLocked(new TdsApi.TdsRequest(company, customer, FiTds.RECEIVABLE, null, date, lines));
        TdsApi.TdsComputation c = lk.computation();
        if (lk.row() == null && !c.refused()) return new Plan(List.of(), List.of(), List.of(), 0, null, c.reason());   // no code in force / switched off: nothing to do
        if (c.refused()) {
            String exc = shortfall > 0 ? raise(receipt, company, customer, chosen, payResidual, shortfall, 0, "REFUSED", c.reason(), by) : null;
            return new Plan(List.of(), List.of(), List.of(), 0, exc, c.reason());
        }
        TdsPositionStore.Row row = lk.row();
        String code = c.code();
        if (!c.applicable()) {
            // below the threshold, or a certificate covers it: the payment still counts toward the annual total
            tds.record(company, customer, FiTds.RECEIVABLE, code, c.taxYear(), credited(c.baseMinor(), payResidual, sumRes), 0, credited(c.certificateCoveredMinor(), payResidual, sumRes));
            return new Plan(List.of(), List.of(), List.of(), 0, null, c.reason());
        }
        long expected = c.deductedMinor(), tol = tolerance(company, sumRes);
        if (shortfall <= 0) {
            tds.record(company, customer, FiTds.RECEIVABLE, code, c.taxYear(), c.baseMinor(), 0, c.certificateCoveredMinor());
            return new Plan(List.of(), List.of(), List.of(), 0, null, "The invoices were paid in full: no deduction was taken by the customer.");
        }
        if (Math.abs(shortfall - expected) > tol) {
            String exc = raise(receipt, company, customer, chosen, payResidual, shortfall, expected, "OUTSIDE_TOLERANCE",
                    "The shortfall " + shortfall + " differs from the expected deduction " + expected + " by " + (shortfall - expected) + ", more than the tolerance " + tol + " (minor units). Nothing was written off; the residual stays open.", by);
            tds.record(company, customer, FiTds.RECEIVABLE, code, c.taxYear(), credited(c.baseMinor(), payResidual, sumRes), 0, credited(c.certificateCoveredMinor(), payResidual, sumRes));
            return new Plan(List.of(), List.of(), List.of(), 0, exc, "Shortfall outside tolerance.");
        }

        // ---- the TDS path: allocate the ACTUAL shortfall over the invoices in proportion to the expected deduction, put the rounding variance on the largest --------------------------
        List<TdsApi.LineResult> lr = c.lines();
        long[] d = new long[lr.size()];
        int largest = 0;
        for (int k = 0; k < lr.size(); k++) { d[k] = lr.get(k).deductedMinor(); if (d[k] > d[largest]) largest = k; }
        d[largest] += shortfall - expected;
        if (d[largest] <= 0) {
            String exc = raise(receipt, company, customer, chosen, payResidual, shortfall, expected, "OUTSIDE_TOLERANCE", "The variance " + (shortfall - expected) + " cannot be placed on the largest deduction without making it negative.", by);
            tds.record(company, customer, FiTds.RECEIVABLE, code, c.taxYear(), credited(c.baseMinor(), payResidual, sumRes), 0, credited(c.certificateCoveredMinor(), payResidual, sumRes));
            return new Plan(List.of(), List.of(), List.of(), 0, exc, "Variance cannot be placed.");
        }
        Doc codeDoc = lk.code();
        String key = TdsService.determinationValue(codeDoc, FiTds.RECEIVABLE);
        String quarter = tds.quarter(company, date);
        String tan = Data.str(lk.partyRow() == null ? Map.of() : lk.partyRow().data(), "tan");
        List<Long> itemIds = new ArrayList<>();
        List<String> entries = new ArrayList<>(), fis = new ArrayList<>();
        long booked = 0, certLeft = c.certificateCoveredMinor();
        long[] cov = new long[lr.size()];
        for (int k = 0; k < lr.size(); k++) { cov[k] = Math.min(certLeft, lr.get(k).baseMinor()); certLeft -= cov[k]; }
        for (int k = 0; k < lr.size(); k++) {
            if (d[k] <= 0) continue;
            OpenItem inv = chosen.get(k);
            String number = numbering.next("FI_" + FiTds.TDSENTRY, "*", 0);
            PostingResult pr = posting.post(new PostingRequest(FiTds.EVENT_RECEIVABLE_BOOK, company, date, receipt.currency(), "fi", SOURCE_TYPE, number, customer,
                    "TDS deducted by customer on " + inv.entryNumber(), receipt.number(), Map.of(), List.of(new PostingRequest.Item("AMOUNT", d[k], Map.of("taxCode", key), "TDS " + c.sectionRef() + " on " + inv.entryNumber())),
                    List.of(new DocumentRef(com.alphaxine.alphavyne.fi.api.BusinessEvents.FI_DOCUMENT, com.alphaxine.alphavyne.fi.api.BusinessEvents.fiDocumentId(company, inv.entryNumber()))), by.username()));
            for (OpenItem oi : subledger.openItems(company, "AR", customer, true)) if (oi.entryNumber().equals(pr.documentNumber()) && oi.residualTxn() < 0) itemIds.add(oi.id());
            long covThis = cov[k];
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("companyCode", company); data.put("party", customer); data.put("direction", FiTds.RECEIVABLE); if (tan != null) data.put("tan", tan);
            data.put("tdsCode", code); data.put("sectionRef", c.sectionRef()); data.put("taxYear", c.taxYear()); data.put("quarter", quarter); data.put("docDate", date.toString()); data.put("currency", receipt.currency());
            data.put("baseMinor", lr.get(k).baseMinor()); data.put("rateBp", c.rateBp()); data.put("expectedMinor", lr.get(k).deductedMinor()); data.put("deductedMinor", d[k]);
            data.put("sourceDoc", inv.entryNumber()); data.put("receiptNumber", receipt.number()); data.put("fiNumber", pr.documentNumber()); data.put("certCoveredMinor", covThis);
            if (c.certificate() != null) data.put("certificateNote", c.certificate());
            if (!c.warnings().isEmpty()) data.put("reason", String.join(" ", c.warnings()));
            Instant at = now();
            store().insert(new Doc(0, FiTds.TDSENTRY, number, company, FiTds.S_OPEN, customer, date, receipt.currency(), d[k], data, by.username(), at, by.username(), at, 0));
            entries.add(number); fis.add(pr.documentNumber()); booked += d[k];
        }
        tds.record(company, customer, FiTds.RECEIVABLE, code, c.taxYear(), c.baseMinor(), booked, c.certificateCoveredMinor());
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_RECEIVABLE_BOOKED", "CUSTRECEIPT", receipt.number()).withDetail("customer " + customer + ", code " + code + ", entries " + entries + ", deducted " + booked + ", expected " + expected + ", threshold crossed on this payment: " + c.thresholdCrossedOnThisPayment()));
        return new Plan(itemIds, entries, fis, booked, null, c.thresholdCrossedOnThisPayment() ? "Threshold crossed on this payment." : "",
                Data.mapOf("code", code, "taxYear", c.taxYear(), "base", c.baseMinor(), "deducted", booked, "cert", c.certificateCoveredMinor()));
    }

    /** The part of a base that this application credits when it does not clear in full: proportional to the cash, never more than the whole. */
    static long credited(long base, long cash, long total) {
        if (total <= 0 || cash <= 0) return 0;
        if (cash >= total) return base;
        return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(cash)).divide(BigDecimal.valueOf(total), 0, RoundingMode.DOWN).longValueExact();
    }

    // ---- exceptions -----------------------------------------------------------------------------------------------------------------------

    private String raise(Doc receipt, String company, String customer, List<OpenItem> chosen, long payResidual, long shortfall, long expected, String reasonCode, String note, Principal by) {
        String number = numbering.next("FI_" + FiTds.TDSEXC, "*", 0);
        Map<String, Object> data = Data.mapOf("companyCode", company, "party", customer, "docDate", receipt.docDate().toString(), "currency", receipt.currency(), "direction", FiTds.RECEIVABLE, "reasonCode", reasonCode,
                "receiptNumber", receipt.number(), "invoices", String.join(",", chosen.stream().map(OpenItem::entryNumber).toList()), "residualMinor", chosen.stream().mapToLong(OpenItem::residualTxn).sum(),
                "receivedMinor", payResidual, "actualShortMinor", shortfall, "expectedMinor", expected, "differenceMinor", shortfall - expected, "note", note);
        Instant at = now();
        store().insert(new Doc(0, FiTds.TDSEXC, number, company, "OPEN", customer, receipt.docDate(), receipt.currency(), Math.abs(shortfall - expected), data, by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_EXCEPTION_RAISED", FiTds.TDSEXC, number).withDetail(reasonCode + ": " + note));
        return number;
    }

    // ---- unapply ---------------------------------------------------------------------------------------------------------------------------

    /**
     * Reverses the TDS part of the LAST application of a receipt, in the caller's transaction: the clearing is taken back to the recorded residuals, every TDS posting is reversed through
     * PostingApi, the entries become REVERSED and the counter gives back what they added. Refuses (nothing changed) if an entry was matched to Form 26AS or written off, or the application is not the last one.
     */
    @SuppressWarnings("unchecked")
    public Doc unapply(Doc receipt, String reason, Principal by) {
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("A reason is required to reverse a TDS application.");
        String company = receipt.companyCode(), customer = Data.str(receipt.data(), "customer");
        refuseAutoWriteoff(company);
        List<Object> apps = receipt.data().get("applications") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        int idx = -1;
        for (int k = apps.size() - 1; k >= 0; k--) if (!Data.bool((Map<String, Object>) apps.get(k), "reversed")) { idx = k; break; }
        if (idx < 0) throw new PlatformException.Conflict("The receipt has no application to reverse.");
        Map<String, Object> app = new LinkedHashMap<>((Map<String, Object>) apps.get(idx));
        List<String> entryNos = app.get("tdsEntries") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
        if (entryNos.isEmpty()) throw new PlatformException.Conflict("The last application of this receipt carried no TDS; only an application with a TDS deduction can be reversed here.");
        List<Doc> entries = new ArrayList<>();
        for (String n : entryNos) {
            Doc e = store().findForUpdate(FiTds.TDSENTRY, n).orElseThrow(() -> new PlatformException.Conflict("TDS entry " + n + " does not exist."));
            if (!FiTds.S_OPEN.equals(e.status())) throw new PlatformException.Conflict("TDS entry " + n + " is " + e.status() + "; only an OPEN entry can be reversed (it was matched to Form 26AS or written off).");
            entries.add(e);
        }
        // lock the counter row first (always before the items and the ledger), then take everything back
        Map<String, Object> pos = (Map<String, Object>) app.get("tdsPosition");
        if (pos == null) throw new PlatformException.Conflict("The application carries no TDS counter record; it cannot be reversed here.");
        tds.lock(company, customer, FiTds.RECEIVABLE, Data.str(pos, "code"), Data.str(pos, "taxYear"));
        long cid = Data.lng(app, "clearingId");
        List<SubledgerService.Restore> before = new ArrayList<>();
        for (Object o : (List<Object>) app.get("before")) { Map<String, Object> m = (Map<String, Object>) o; before.add(new SubledgerService.Restore(Data.lng(m, "item"), Data.lng(m, "residualTxn"), Data.lng(m, "residualLocal"))); }
        try { subledger.restoreClearing(company, cid, before, reason, by.username()); }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Conflict(e.getMessage()); }
        LocalDate today = LocalDate.now(clock);
        for (Doc e : entries) {
            String fi = Data.str(e.data(), "fiNumber");
            PostingResult rev = posting.reverse(new ReversalRequest(company, fi, today, "TDS application of receipt " + receipt.number() + " reversed: " + reason.trim(), "fi", by.username()));
            Map<String, Object> m = new LinkedHashMap<>(e.data());
            m.put("reversedBy", by.username()); m.put("reverseReason", reason.trim()); m.put("reversalFiNumber", rev.documentNumber());
            Instant at = now();
            if (!store().update(new Doc(e.id(), e.kind(), e.number(), e.companyCode(), FiTds.S_REVERSED, e.partnerId(), e.docDate(), e.currency(), e.amount(), m, e.createdBy(), e.createdAt(), by.username(), at, e.version())))
                throw new PlatformException.Conflict("TDS entry " + e.number() + " was changed by someone else; retry.");
        }
        tds.record(company, customer, FiTds.RECEIVABLE, Data.str(pos, "code"), Data.str(pos, "taxYear"), -Data.lng(pos, "base"), -Data.lng(pos, "deducted"), -Data.lng(pos, "cert"));
        long unapplied = 0;
        long payItem = Data.lng(receipt.data(), "receiptItem");
        for (OpenItem i : subledger.openItems(company, "AR", customer, true)) if (i.id() == payItem) unapplied = -i.residualTxn();
        app.put("reversed", true); app.put("reversedBy", by.username()); app.put("reverseReason", reason.trim());
        apps.set(idx, app);
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_APPLICATION_REVERSED", "CUSTRECEIPT", receipt.number()).withDetail("entries " + entryNos + " reversed, clearing " + cid + " taken back: " + reason.trim()));
        return receipt.put("unapplied", unapplied).put("applications", apps);
    }

    // ---- register, positions, 26AS ----------------------------------------------------------------------------------------------------------

    public record RegisterRow(String entry, String party, String tan, String code, String sectionRef, String taxYear, String quarter, String invoice, String receipt, long baseMinor, long deductedMinor,
                              boolean certificateReceived, String status, String direction, String challan) {}

    /** TDS register (receivable or payable): one row per entry, newest first. */
    public List<RegisterRow> register(String company, String direction, String taxYear, String party, String status) {
        List<RegisterRow> out = new ArrayList<>();
        for (Doc e : store().list(RecordStore.Query.of(FiTds.TDSENTRY).company(company).limit(5000))) {
            Map<String, Object> m = e.data();
            if (direction != null && !direction.equals(Data.str(m, "direction"))) continue;
            if (taxYear != null && !taxYear.equals(Data.str(m, "taxYear"))) continue;
            if (party != null && !party.equals(Data.str(m, "party"))) continue;
            if (status != null && !status.equals(e.status())) continue;
            out.add(new RegisterRow(e.number(), Data.str(m, "party"), Data.str(m, "tan"), Data.str(m, "tdsCode"), Data.str(m, "sectionRef"), Data.str(m, "taxYear"), Data.str(m, "quarter"), Data.str(m, "sourceDoc"),
                    Data.str(m, "receiptNumber"), Data.lng(m, "baseMinor"), Data.lng(m, "deductedMinor"), Data.str(m, "certificateRef") != null, e.status(), Data.str(m, "direction"), Data.str(m, "challan")));
        }
        out.sort(Comparator.comparing(RegisterRow::entry).reversed());
        return out;
    }

    public record Candidate(String row, String deductorTan, String sectionCode, long amountMinor, long difference) {}

    public record MatchRow(String entry, String party, String tan, String sectionRef, String taxYear, long deductedMinor, String result, List<Candidate> candidates) {}

    private boolean rowMatches(Doc entry, Doc row, long tol) {
        Map<String, Object> e = entry.data(), r = row.data();
        return Data.str(e, "tan") != null && Data.str(e, "tan").equalsIgnoreCase(Data.str(r, "deductorTan")) && Data.str(e, "sectionRef") != null && Data.str(e, "sectionRef").equals(Data.str(r, "sectionCode"))
                && Data.str(e, "taxYear").equals(Data.str(r, "taxYear")) && entry.companyCode().equals(row.companyCode()) && Math.abs(Data.lng(e, "deductedMinor") - Data.lng(r, "amountMinor")) <= tol;
    }

    /**
     * The Form 26AS match view (read only; it never confirms anything): OPEN receivable entries against imported rows that agree on deductor TAN, section code, tax year and amount within
     * {@code fi.tds.recon_tolerance_minor}. A single candidate is UNIQUE, several are AMBIGUOUS (a person chooses), none is NONE.
     */
    public List<MatchRow> matchView(String company, String taxYear) {
        long tol = config.number(FiTds.CFG_RECON_TOLERANCE, company);
        List<Doc> rows = store().list(RecordStore.Query.of(FiTds.TDS26AS).company(company).status("UNMATCHED").limit(5000));
        List<MatchRow> out = new ArrayList<>();
        for (Doc e : store().list(RecordStore.Query.of(FiTds.TDSENTRY).company(company).status(FiTds.S_OPEN).limit(5000))) {
            if (!FiTds.RECEIVABLE.equals(Data.str(e.data(), "direction")) || (taxYear != null && !taxYear.equals(Data.str(e.data(), "taxYear")))) continue;
            List<Candidate> cands = rows.stream().filter(r -> rowMatches(e, r, tol)).map(r -> new Candidate(r.number(), Data.str(r.data(), "deductorTan"), Data.str(r.data(), "sectionCode"), Data.lng(r.data(), "amountMinor"),
                    Data.lng(r.data(), "amountMinor") - Data.lng(e.data(), "deductedMinor"))).toList();
            out.add(new MatchRow(e.number(), Data.str(e.data(), "party"), Data.str(e.data(), "tan"), Data.str(e.data(), "sectionRef"), Data.str(e.data(), "taxYear"), Data.lng(e.data(), "deductedMinor"),
                    cands.isEmpty() ? "NONE" : cands.size() == 1 ? "UNIQUE" : "AMBIGUOUS", cands));
        }
        return out;
    }

    /** Confirms a match (the transition "match26as" of a TDSENTRY): re-checks the criteria, marks the row matched, and returns the entry data to store. */
    public Map<String, Object> confirmMatch(Doc entry, String rowNumber, Principal by) {
        Doc row = store().findForUpdate(FiTds.TDS26AS, rowNumber).orElseThrow(() -> new PlatformException.Invalid("Form 26AS row " + rowNumber + " does not exist."));
        if (!"UNMATCHED".equals(row.status())) throw new PlatformException.Conflict("Form 26AS row " + rowNumber + " is already " + row.status() + ".");
        if (!FiTds.RECEIVABLE.equals(Data.str(entry.data(), "direction"))) throw new PlatformException.Invalid("Only a receivable entry is matched to Form 26AS.");
        long tol = config.number(FiTds.CFG_RECON_TOLERANCE, entry.companyCode());
        if (!rowMatches(entry, row, tol)) throw new PlatformException.Invalid("Row " + rowNumber + " does not match entry " + entry.number() + " on deductor TAN, section code, tax year and amount (tolerance " + tol + ").");
        Map<String, Object> rd = new LinkedHashMap<>(row.data());
        rd.put("matchedEntry", entry.number());
        Instant at = now();
        if (!store().update(new Doc(row.id(), row.kind(), row.number(), row.companyCode(), "MATCHED", row.partnerId(), row.docDate(), row.currency(), row.amount(), rd, row.createdBy(), row.createdAt(), by.username(), at, row.version())))
            throw new PlatformException.Conflict("Row " + rowNumber + " was changed by someone else; retry.");
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_26AS_MATCHED", FiTds.TDSENTRY, entry.number()).withDetail("row " + rowNumber));
        Map<String, Object> m = new LinkedHashMap<>(entry.data());
        m.put("matched26asRow", rowNumber);
        return m;
    }

    /** Entries still OPEN after the quarter they belong to has ended: a Finance action item, surfaced as a count, never auto-written off. */
    public long unmatchedAfterQuarterClose(String company, LocalDate today) {
        long n = 0;
        for (Doc e : store().list(RecordStore.Query.of(FiTds.TDSENTRY).company(company).status(FiTds.S_OPEN).limit(5000)))
            if (FiTds.RECEIVABLE.equals(Data.str(e.data(), "direction")) && e.docDate() != null && tds.quarterEnd(company, e.docDate()).isBefore(today)) n++;
        return n;
    }


    // ---- status and configuration check ------------------------------------------------------------------------------------------------------

    public record Finding(String severity, String subject, String message) {}

    /** Whether TDS is on for the company and what is configured; nothing is posted from here. */
    public Map<String, Object> status(String company) {
        LocalDate today = LocalDate.now(clock);
        List<Doc> codes = tds.refs(FiTds.TDSCODE).stream().filter(d -> "ACTIVE".equals(d.status())).toList();
        long signed = codes.stream().filter(d -> Data.str(d.data(), "signOffName") != null && Data.str(d.data(), "signOffDate") != null).count();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("company", company); m.put("enabled", enabled(company)); m.put("autoWriteoffSetting", config.bool(FiTds.CFG_AUTO_WRITEOFF, company));
        m.put("codes", (long) codes.size()); m.put("signedCodes", signed); m.put("unsignedCodes", codes.size() - signed);
        m.put("partyAssignments", (long) tds.refs(FiTds.TDSPARTY).stream().filter(d -> "ACTIVE".equals(d.status())).count());
        m.put("certificates", (long) tds.refs(FiTds.TDSCERT).stream().filter(d -> "ACTIVE".equals(d.status())).count());
        m.put("taxYear", tds.taxYear(company, today)); m.put("quarter", tds.quarter(company, today)); m.put("periodLabel", config.string(FiTds.CFG_PERIOD_LABEL, company));
        m.put("openExceptions", (long) openExceptions(company).size());
        m.put("unmatchedAfterQuarterClose", unmatchedAfterQuarterClose(company, today));
        m.put("note", "Mechanism only: no rate, threshold or section reference ships with the product. The rate table is reference data (TDSCODE) that a chartered accountant signs; an unsigned code is refused. Nothing is filed and no certificate or return is produced.");
        return m;
    }

    /** Problems in the TDS configuration that would make a deduction refuse or misbehave. */
    public List<Finding> check() {
        List<Finding> out = new ArrayList<>();
        List<Doc> codes = tds.refs(FiTds.TDSCODE);
        for (Doc c : codes) {
            if (!"ACTIVE".equals(c.status())) continue;
            if (Data.str(c.data(), "signOffName") == null || Data.str(c.data(), "signOffDate") == null) out.add(new Finding("ERROR", c.number(), "Not signed off: the engine refuses this code until the sign-off name and date are entered by the person who signed the table (Q-CA-09)."));
            if (Boolean.TRUE.equals(c.data().get("doNotUse"))) { for (Doc p : tds.refs(FiTds.TDSPARTY)) if ("ACTIVE".equals(p.status()) && c.number().equals(Data.str(p.data(), "tdsCode"))) out.add(new Finding("ERROR", p.number(), "Assigned to TDS code " + c.number() + ", which is marked do-not-use (A-723): end the assignment.")); }
            String key = TdsService.determinationValue(c, FiTds.RECEIVABLE);
            if (!TdsService.DETERMINATION_VALUE.matcher(key).matches()) out.add(new Finding("ERROR", c.number(), "The receivable account key '" + key + "' must be 1-20 characters of letters, digits, _ . -."));
        }
        for (Doc p : tds.refs(FiTds.TDSPARTY)) {
            if (!"ACTIVE".equals(p.status())) continue;
            if (codes.stream().noneMatch(c -> c.number().equals(Data.str(p.data(), "tdsCode")))) out.add(new Finding("ERROR", p.number(), "Refers to TDS code " + Data.str(p.data(), "tdsCode") + ", which does not exist."));
            for (Doc q : tds.refs(FiTds.TDSPARTY)) {
                if (q.number().compareTo(p.number()) <= 0 || !"ACTIVE".equals(q.status())) continue;
                if (Data.str(p.data(), "party").equals(Data.str(q.data(), "party")) && Data.str(p.data(), "direction").equals(Data.str(q.data(), "direction")) && Data.str(p.data(), "companyCode").equals(Data.str(q.data(), "companyCode"))) {
                    String pf = Data.str(p.data(), "validFrom"), pt = Data.str(p.data(), "validTo") == null ? "9999-12-31" : Data.str(p.data(), "validTo");
                    String qf = Data.str(q.data(), "validFrom"), qt = Data.str(q.data(), "validTo") == null ? "9999-12-31" : Data.str(q.data(), "validTo");
                    if (pf.compareTo(qt) <= 0 && qf.compareTo(pt) <= 0) out.add(new Finding("ERROR", p.number() + " / " + q.number(), "Two code assignments of the same party overlap in time: the engine would refuse every payment in the overlap."));
                }
            }
        }
        if (config.bool(FiTds.CFG_AUTO_WRITEOFF, null)) out.add(new Finding("ERROR", FiTds.CFG_AUTO_WRITEOFF, "This setting must stay false."));
        return out;
    }

    public List<Doc> openExceptions(String company) { return store().list(RecordStore.Query.of(FiTds.TDSEXC).company(company).status("OPEN").limit(2000)); }
}
