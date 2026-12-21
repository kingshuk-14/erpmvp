package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.InvoiceTaxSplit;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.api.TdsApi;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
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
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * TDS payable (WP-03): withholding on vendor payments, the challan register and the quarterly data extract. Runs inside the transaction of the payment run (PaymentRunService) and posts only through
 * {@link PostingApi}. Withholding happens at the PAYMENT, never at invoice posting: an unpaid invoice creates no liability.
 *
 * <p>Concurrency: the payment takes the row lock on the threshold counter (TdsService.computeLocked, fi.tds_position) before it decides and holds it until the transaction of the payment run ends, the same
 * choice and the same lock order as the receivable side (counter first, then open items, then the ledger). The proposal reads the counter WITHOUT a lock (a preview); if the counter moved before the run is
 * posted, posting refuses and asks for a new proposal rather than withholding a different amount than the one that was approved.
 *
 * <p>Fail closed: an unsigned code, two codes in force, an unknown tax split (for a base that excludes tax), a PAN status that is not recorded, or a payee without PAN while fi.tds.higher_rate_no_pan_bp is unset
 * make the vendor drop out of the proposal with a reason and a TDS exception; nothing is withheld on a guess.
 */
@Service
public class TdsPayableService {
    private final TdsService tds;
    private final RecordStores stores;
    private final PostingApi posting;
    private final SubledgerService subledger;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final List<InvoiceTaxSplit> splits;
    private final AuditLog audit;
    private final Clock clock;

    public TdsPayableService(TdsService tds, RecordStores stores, PostingApi posting, SubledgerService subledger, NumberingApi numbering, ConfigApi config, OrgDirectory org, List<InvoiceTaxSplit> splits, AuditLog audit, Clock clock) {
        this.tds = tds; this.stores = stores; this.posting = posting; this.subledger = subledger; this.numbering = numbering; this.config = config; this.org = org; this.splits = splits; this.audit = audit; this.clock = clock;
    }

    RecordStore store() { return stores.of("fi"); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    public boolean enabled(String company) { return config.bool(FiTds.CFG_PAYABLE_ENABLED, company); }

    // ---- proposal ---------------------------------------------------------------------------------------------------------------------------

    /** What the proposal shows for one vendor. {@code tdsMinor} is a preview from the unlocked counter. */
    public record Preview(boolean applicable, boolean refused, String code, long baseMinor, long tdsMinor, int rateBp, String reason, List<String> warnings) {}

    /**
     * The TDS lines of the invoices among the items. A credit note that is LINKED to an invoice (TDSCREDITLINK, A-725) reduces THAT invoice's base before withholding, oldest line first, never below zero and
     * the separately shown tax is scaled with the reduced residual. A credit note that is not linked, and a payment on account, still reduce the payment but not the base.
     */
    private List<TdsApi.Line> lines(String company, List<OpenItem> items) {
        Map<String, Long> credit = new LinkedHashMap<>();   // invoice accounting document -> credit still to apply to it
        for (OpenItem i : items) {
            if (i.residualTxn() >= 0) continue;
            String inv = linkedInvoice(company, i.entryNumber());
            if (inv != null) credit.merge(inv, -i.residualTxn(), Long::sum);
        }
        List<TdsApi.Line> lines = new ArrayList<>();
        for (OpenItem i : items) {
            if (i.residualTxn() <= 0) continue;
            long take = Math.min(i.residualTxn(), credit.getOrDefault(i.entryNumber(), 0L));
            if (take > 0) credit.merge(i.entryNumber(), -take, Long::sum);
            long eff = i.residualTxn() - take;
            if (eff <= 0) continue;   // fully cancelled by its credit note: no base
            Optional<InvoiceTaxSplit.Split> split = splits.stream().map(s -> s.find(company, FiTds.PAYABLE, i.entryNumber())).filter(Optional::isPresent).map(Optional::get).findFirst();
            long taxRem = split.map(sp -> BigDecimal.valueOf(sp.taxMinor()).multiply(BigDecimal.valueOf(eff)).divide(BigDecimal.valueOf(i.amountTxn()), 0, RoundingMode.DOWN).longValueExact()).orElse(0L);
            lines.add(new TdsApi.Line(i.entryNumber(), eff, Math.min(taxRem, eff), split.isPresent()));
        }
        return lines;
    }

    private String linkedInvoice(String company, String creditEntry) {
        for (Doc l : store().list(RecordStore.Query.of(FiTds.TDSCREDITLINK).company(company).status(FiTds.S_ACTIVE).data("creditEntry", creditEntry).limit(5))) return Data.str(l.data(), "invoiceEntry");
        return null;
    }

    /** Validates a credit-note link before it is saved: both are items of the same vendor in the accounts-payable sub-ledger, one negative and one positive, same currency; a credit note is linked once. */
    Doc creditLinkBeforeSave(Doc d, boolean creating) {
        if (!creating) return d;
        String company = d.companyCode(), vendor = Data.str(d.data(), "party"), cr = Data.str(d.data(), "creditEntry"), inv = Data.str(d.data(), "invoiceEntry");
        if (cr.equals(inv)) throw new PlatformException.Invalid("A credit note cannot be linked to itself.");
        List<OpenItem> all = subledger.openItems(company, "AP", vendor, false);
        OpenItem c = all.stream().filter(i -> i.entryNumber().equals(cr) && i.amountTxn() < 0).findFirst().orElseThrow(() -> new PlatformException.Invalid("Document " + cr + " is not a credit note (a negative vendor item) of vendor " + vendor + " in company code " + company + "."));
        OpenItem v = all.stream().filter(i -> i.entryNumber().equals(inv) && i.amountTxn() > 0).findFirst().orElseThrow(() -> new PlatformException.Invalid("Document " + inv + " is not an invoice (a positive vendor item) of vendor " + vendor + " in company code " + company + "."));
        if (!c.currency().equals(v.currency())) throw new PlatformException.Invalid("The credit note and the invoice are in different currencies.");
        if (linkedInvoice(company, cr) != null) throw new PlatformException.Conflict("Credit note " + cr + " is already linked to an invoice; cancel that link first.");
        return d;
    }

    public Preview preview(String company, String vendor, List<OpenItem> items, LocalDate payDate) {
        List<TdsApi.Line> lines = lines(company, items);
        if (lines.isEmpty()) return new Preview(false, false, null, 0, 0, 0, "No invoice among the items.", List.of());
        TdsApi.TdsComputation c = tds.compute(new TdsApi.TdsRequest(company, vendor, FiTds.PAYABLE, null, payDate, lines));
        return new Preview(c.applicable(), c.refused(), c.code(), c.baseMinor(), c.applicable() ? c.deductedMinor() : 0, c.rateBp(), c.reason(), c.warnings());
    }

    /** Raises a TDS exception for Finance (the vendor is left out of the proposal). */
    public String raise(String company, String vendor, LocalDate date, String currency, String runNumber, String note, Principal by) { return raise(company, vendor, date, currency, runNumber, "REFUSED", note, by); }

    /** As above with the reason code: REFUSED (the vendor is left out of the run) or NO_VALID_PAN (the payment went ahead at the higher rate and Finance has to obtain the PAN, A-720). */
    public String raise(String company, String vendor, LocalDate date, String currency, String runNumber, String reasonCode, String note, Principal by) {
        String number = numbering.next("FI_" + FiTds.TDSEXC, "*", 0);
        Map<String, Object> data = Data.mapOf("companyCode", company, "party", vendor, "docDate", date.toString(), "currency", currency, "direction", FiTds.PAYABLE, "reasonCode", reasonCode, "receiptNumber", runNumber, "note", note);
        Instant at = now();
        store().insert(new Doc(0, FiTds.TDSEXC, number, company, "OPEN", vendor, date, currency, 0, data, by.username(), at, by.username(), at, 0));
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_EXCEPTION_RAISED", FiTds.TDSEXC, number).withDetail(reasonCode + ": " + note));
        return number;
    }

    // ---- posting ----------------------------------------------------------------------------------------------------------------------------

    /** The outcome of one vendor payment. */
    public record Paid(PostingResult result, long tdsMinor, String entry, Map<String, Object> position) {}

    /** Locks the counter, decides, posts the payment (with withholding when due) and records the entry and the counter. The caller clears the items against the payment item afterwards. */
    public Paid pay(String runNumber, String company, String vendor, List<OpenItem> items, long net, LocalDate date, String currency, long proposedTds, Principal by) {
        TdsService.Locked lk = tds.computeLocked(new TdsApi.TdsRequest(company, vendor, FiTds.PAYABLE, null, date, lines(company, items)));
        TdsApi.TdsComputation c = lk.computation();
        if (c.refused()) throw new PlatformException.Conflict("TDS for vendor " + vendor + " is refused (" + c.reason() + "); the payment run is not posted. Resolve it and propose again.");
        long tdsMinor = lk.row() != null && c.applicable() ? c.deductedMinor() : 0;
        if (tdsMinor != proposedTds)
            throw new PlatformException.Conflict("The TDS position of vendor " + vendor + " changed since the proposal (proposed withholding " + proposedTds + ", now " + tdsMinor + " minor units); propose again.");
        if (tdsMinor >= net) throw new PlatformException.Conflict("The withholding " + tdsMinor + " is not less than the payment " + net + " to vendor " + vendor + " (credits netted); the run cannot post.");
        List<PostingRequest.Item> posted = new ArrayList<>();
        String event;
        if (tdsMinor > 0) {
            event = FiTds.EVENT_PAYABLE_PAYMENT;
            posted.add(new PostingRequest.Item("GROSS", net));
            posted.add(new PostingRequest.Item("NET", net - tdsMinor));
            posted.addAll(tds.payableLines(c));
        } else {
            event = BusinessEvents.VENDOR_PAYMENT;
            posted.add(new PostingRequest.Item("AMOUNT", net));
        }
        PostingResult r = posting.post(new PostingRequest(event, company, date, currency, "fi", PaymentRunService.SOURCE_PAY, runNumber + "/" + vendor, vendor, "Payment run " + runNumber, runNumber, Map.of(), posted, List.of(), by.username()));
        if (c.noPanHigherRate() && tdsMinor > 0 && c.certificate() == null)   // no valid PAN and no certificate: the payment proceeds at the higher rate, Finance gets it on the exception list (A-720)
            raise(company, vendor, date, currency, runNumber, "NO_VALID_PAN", "No valid PAN on the vendor master: withheld at the higher rate of " + c.rateBp() + " basis points (" + FiTds.CFG_HIGHER_RATE_NO_PAN_BP + "), " + tdsMinor + " minor units on code " + c.code() + ". Obtain a valid PAN or a lower-deduction certificate.", by);
        if (lk.row() == null) return new Paid(r, 0, null, Map.of());   // no code in force for this vendor: nothing to count
        tds.record(company, vendor, FiTds.PAYABLE, c.code(), c.taxYear(), c.baseMinor(), tdsMinor, c.certificateCoveredMinor());
        Map<String, Object> pos = Data.mapOf("code", c.code(), "taxYear", c.taxYear(), "base", c.baseMinor(), "deducted", tdsMinor, "cert", c.certificateCoveredMinor());
        String entry = null;
        if (tdsMinor > 0) {
            entry = numbering.next("FI_" + FiTds.TDSENTRY, "*", 0);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("companyCode", company); data.put("party", vendor); data.put("direction", FiTds.PAYABLE); data.put("tdsCode", c.code()); data.put("sectionRef", c.sectionRef());
            data.put("taxYear", c.taxYear()); data.put("quarter", tds.quarter(company, date)); data.put("docDate", date.toString()); data.put("currency", currency);
            data.put("baseMinor", c.baseMinor()); data.put("rateBp", c.rateBp()); data.put("expectedMinor", tdsMinor); data.put("deductedMinor", tdsMinor);
            data.put("sourceDoc", runNumber + "/" + vendor); data.put("receiptNumber", runNumber); data.put("fiNumber", r.documentNumber()); data.put("certCoveredMinor", c.certificateCoveredMinor());
            if (c.certificate() != null) data.put("certificateNote", c.certificate());
            if (!c.warnings().isEmpty()) data.put("reason", String.join(" ", c.warnings()));
            Instant at = now();
            store().insert(new Doc(0, FiTds.TDSENTRY, entry, company, FiTds.S_OPEN, vendor, date, currency, tdsMinor, data, by.username(), at, by.username(), at, 0));
            audit.record(AuditEvent.of(by.username(), "fi", "TDS_PAYABLE_WITHHELD", "PAYRUN", runNumber).withDetail("vendor " + vendor + ", code " + c.code() + ", entry " + entry + ", withheld " + tdsMinor + ", threshold crossed on this payment: " + c.thresholdCrossedOnThisPayment()));
        }
        return new Paid(r, tdsMinor, entry, pos);
    }

    // ---- reversal ---------------------------------------------------------------------------------------------------------------------------

    /**
     * Reverses one posted vendor payment of a run: counter locked first, the clearing taken back to the recorded residuals, the payment posting reversed through PostingApi, the TDS entry marked REVERSED and the
     * counter given back. Refuses (nothing changed) when the entry was deposited with a challan.
     */
    @SuppressWarnings("unchecked")
    public void reversePayment(String runNumber, String company, Map<String, Object> payment, String reason, Principal by) {
        String vendor = Data.str(payment, "vendor");
        if (payment.get("before") == null || payment.get("clearingId") == null)
            throw new PlatformException.Conflict("The payment to vendor " + vendor + " carries no clearing record (the run was posted before fi.tds.payable_enabled was switched on); it cannot be reversed here.");
        String entryNo = Data.str(payment, "tdsEntry");
        Doc entry = null;
        if (entryNo != null) {
            entry = store().findForUpdate(FiTds.TDSENTRY, entryNo).orElseThrow(() -> new PlatformException.Conflict("TDS entry " + entryNo + " does not exist."));
            if (!FiTds.S_OPEN.equals(entry.status())) throw new PlatformException.Conflict("TDS entry " + entryNo + " is " + entry.status() + "; the run cannot be reversed.");
            if (Data.str(entry.data(), "challan") != null) throw new PlatformException.Conflict("TDS entry " + entryNo + " was deposited with challan " + Data.str(entry.data(), "challan") + "; the run cannot be reversed while a deposit refers to it.");
        }
        Map<String, Object> pos = (Map<String, Object>) payment.get("tdsPosition");
        if (pos != null && !pos.isEmpty()) tds.lock(company, vendor, FiTds.PAYABLE, Data.str(pos, "code"), Data.str(pos, "taxYear"));
        List<SubledgerService.Restore> before = new ArrayList<>();
        for (Object o : (List<Object>) payment.get("before")) { Map<String, Object> m = (Map<String, Object>) o; before.add(new SubledgerService.Restore(Data.lng(m, "item"), Data.lng(m, "residualTxn"), Data.lng(m, "residualLocal"))); }
        try { subledger.restoreClearing(company, Data.lng(payment, "clearingId"), before, reason, by.username()); }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Conflict(e.getMessage()); }
        PostingResult rev = posting.reverse(new ReversalRequest(company, Data.str(payment, "fiNumber"), LocalDate.now(clock), "Payment run " + runNumber + " reversed: " + reason.trim(), "fi", by.username()));
        if (entry != null) {
            Map<String, Object> m = new LinkedHashMap<>(entry.data());
            m.put("reversedBy", by.username()); m.put("reverseReason", reason.trim()); m.put("reversalFiNumber", rev.documentNumber());
            if (!store().update(new Doc(entry.id(), entry.kind(), entry.number(), entry.companyCode(), FiTds.S_REVERSED, entry.partnerId(), entry.docDate(), entry.currency(), entry.amount(), m, entry.createdBy(), entry.createdAt(), by.username(), now(), entry.version())))
                throw new PlatformException.Conflict("TDS entry " + entryNo + " was changed by someone else; retry.");
        }
        if (pos != null && !pos.isEmpty()) tds.record(company, vendor, FiTds.PAYABLE, Data.str(pos, "code"), Data.str(pos, "taxYear"), -Data.lng(pos, "base"), -Data.lng(pos, "deducted"), -Data.lng(pos, "cert"));
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_PAYABLE_REVERSED", "PAYRUN", runNumber).withDetail("vendor " + vendor + ", entry " + entryNo + ": " + reason.trim()));
    }

    // ---- challan register -------------------------------------------------------------------------------------------------------------------

    private Doc codeOf(String code) { return store().find("ref." + FiTds.TDSCODE, code).orElseThrow(() -> new PlatformException.Invalid("TDS code " + code + " does not exist.")); }

    /** Undeposited payable entries of a code, tax year and quarter, oldest first. */
    List<Doc> undeposited(String company, String code, String taxYear, String quarter) {
        List<Doc> out = new ArrayList<>();
        for (Doc e : store().list(RecordStore.Query.of(FiTds.TDSENTRY).company(company).status(FiTds.S_OPEN).limit(20000))) {
            Map<String, Object> d = e.data();
            if (!FiTds.PAYABLE.equals(Data.str(d, "direction")) || !code.equals(Data.str(d, "tdsCode")) || !taxYear.equals(Data.str(d, "taxYear")) || !quarter.equals(Data.str(d, "quarter")) || Data.str(d, "challan") != null) continue;
            out.add(e);
        }
        out.sort(Comparator.comparing(Doc::number));
        return out;
    }

    /** Locks the rows (inside the transaction of the deposit) and re-reads them, dropping any that another deposit took meanwhile. */
    private List<Doc> lockAll(List<Doc> docs) {
        List<Doc> out = new ArrayList<>();
        for (Doc e : docs) { Doc l = store().findForUpdate(FiTds.TDSENTRY, e.number()).orElse(null); if (l != null && Data.str(l.data(), "challan") == null && FiTds.S_OPEN.equals(l.status())) out.add(l); }
        return out;
    }

    /** The open payable of a section and quarter: the withholding not yet deposited. */
    public long openPayable(String company, String code, String taxYear, String quarter) { return undeposited(company, code, taxYear, quarter).stream().mapToLong(e -> Data.lng(e.data(), "deductedMinor")).sum(); }

    Doc challanBeforeSave(Doc d) {
        String company = d.companyCode();
        String currency = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up."));
        Doc code = codeOf(Data.str(d.data(), "tdsCode"));
        long amount = Data.lng(d.data(), "amountMinor");
        if (amount <= 0) throw new PlatformException.Invalid("The amount must be positive.");
        long open = openPayable(company, code.number(), Data.str(d.data(), "taxYear"), Data.str(d.data(), "quarter"));
        if (amount > open) throw new PlatformException.Invalid("The challan amount " + amount + " exceeds the open payable " + open + " of code " + code.number() + " for " + Data.str(d.data(), "taxYear") + " " + Data.str(d.data(), "quarter") + " (minor units).");
        return d.put("sectionCode", Data.str(code.data(), "itAct2025Ref")).withCurrency(currency);
    }

    Doc challanTransition(Doc d, String action, Principal by) {
        if (!"deposit".equals(action)) return d;
        if (!enabled(d.companyCode())) throw new PlatformException.Conflict("TDS payable is switched off for company code " + d.companyCode() + " (" + FiTds.CFG_PAYABLE_ENABLED + ").");
        String company = d.companyCode(), codeId = Data.str(d.data(), "tdsCode"), year = Data.str(d.data(), "taxYear"), q = Data.str(d.data(), "quarter");
        Doc code = codeOf(codeId);
        long amount = Data.lng(d.data(), "amountMinor");
        List<Doc> pool = lockAll(undeposited(company, codeId, year, q));   // rows locked: two deposits cannot take the same entry
        long open = pool.stream().mapToLong(e -> Data.lng(e.data(), "deductedMinor")).sum();
        if (amount > open) throw new PlatformException.Conflict("The challan amount " + amount + " exceeds the open payable " + open + " of code " + codeId + " for " + year + " " + q + " (minor units).");
        List<Doc> chosen = new ArrayList<>();
        String listed = Data.str(d.data(), "entries");
        if (listed != null && !listed.isBlank()) {
            for (String n : listed.split(",")) {
                String no = n.trim();
                if (no.isEmpty()) continue;
                chosen.add(pool.stream().filter(e -> e.number().equals(no)).findFirst().orElseThrow(() -> new PlatformException.Invalid("Entry " + no + " is not an undeposited payable entry of code " + codeId + " for " + year + " " + q + ".")));
            }
            if (chosen.stream().map(Doc::number).distinct().count() != chosen.size()) throw new PlatformException.Invalid("An entry is listed twice.");
        } else {
            long sum = 0;
            for (Doc e : pool) { if (sum >= amount) break; chosen.add(e); sum += Data.lng(e.data(), "deductedMinor"); }
        }
        long sum = chosen.stream().mapToLong(e -> Data.lng(e.data(), "deductedMinor")).sum();
        if (sum != amount) throw new PlatformException.Invalid("The amount " + amount + " is not the sum of whole entries (" + sum + " for " + chosen.stream().map(Doc::number).toList() + "). List the entries the challan discharges so that they add up to the amount.");
        LocalDate date = LocalDate.parse(Data.str(d.data(), "depositDate"));
        PostingResult r = posting.post(new PostingRequest(FiTds.EVENT_CHALLAN_DEPOSIT, company, date, d.currency(), "fi", "TDSCHALLAN", d.number(), null, "TDS deposited, challan " + Data.str(d.data(), "challanNo"), d.number(), Map.of(),
                List.of(new PostingRequest.Item("AMOUNT", amount, Map.of("taxCode", TdsService.determinationValue(code, FiTds.PAYABLE)), "TDS " + Data.str(code.data(), "itAct2025Ref"))), List.of(), by.username()));
        for (Doc e : chosen) {
            Map<String, Object> m = new LinkedHashMap<>(e.data());
            m.put("challan", d.number());
            if (!store().update(new Doc(e.id(), e.kind(), e.number(), e.companyCode(), e.status(), e.partnerId(), e.docDate(), e.currency(), e.amount(), m, e.createdBy(), e.createdAt(), by.username(), now(), e.version())))
                throw new PlatformException.Conflict("TDS entry " + e.number() + " was changed by someone else; retry.");
        }
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_CHALLAN_DEPOSITED", FiTds.TDSCHALLAN, d.number()).withDetail("code " + codeId + " " + year + " " + q + ", amount " + amount + ", entries " + chosen.stream().map(Doc::number).toList()));
        return d.put("entries", String.join(",", chosen.stream().map(Doc::number).toList())).put("fiNumber", r.documentNumber());
    }

    // ---- data extract -----------------------------------------------------------------------------------------------------------------------

    public static final String EXTRACT_LABEL = "data extract for your filing tool";
    /** First line of the CSV (A-726): the file is a data extract, never a return. FVU, Form 131 and returns stay in the filing tool; no return layout is implied. */
    public static final String EXTRACT_HEADER = "TDS data extract - not a return";

    private static String cell(Object v) {
        String s = v == null ? "" : String.valueOf(v);
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;   // never let a spreadsheet read a value as a formula
        return s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    /** One row per payable entry of the tax year (and quarter, if given) with the fields a return needs. No format validation, no return layout: {@value #EXTRACT_LABEL}. */
    public String extractCsv(String company, String taxYear, String quarter) {
        StringBuilder sb = new StringBuilder(EXTRACT_HEADER + "\nentry,deductee,pan,tds_code,section,nature_code,tax_year,quarter,payment_date,base_minor,rate_bp,deducted_minor,currency,payment_run,accounting_document,challan_no,bsr_code,deposit_date,certificate_ref,status\n");
        List<Doc> rows = store().list(RecordStore.Query.of(FiTds.TDSENTRY).company(company).limit(50000)).stream()
                .filter(e -> FiTds.PAYABLE.equals(Data.str(e.data(), "direction")) && taxYear.equals(Data.str(e.data(), "taxYear")) && (quarter == null || quarter.equals(Data.str(e.data(), "quarter")))).sorted(Comparator.comparing(Doc::number)).toList();
        for (Doc e : rows) {
            Map<String, Object> d = e.data();
            Doc code = store().find("ref." + FiTds.TDSCODE, Data.str(d, "tdsCode")).orElse(null);
            String pan = null;
            for (Doc p : tds.refs(FiTds.TDSPARTY)) if (Data.str(d, "party").equals(Data.str(p.data(), "party")) && FiTds.PAYABLE.equals(Data.str(p.data(), "direction")) && Data.str(d, "tdsCode").equals(Data.str(p.data(), "tdsCode")) && Data.str(p.data(), "pan") != null) pan = Data.str(p.data(), "pan");
            Doc ch = Data.str(d, "challan") == null ? null : store().find(FiTds.TDSCHALLAN, Data.str(d, "challan")).orElse(null);
            List<Object> f = new ArrayList<>(List.of(e.number(), Data.str(d, "party"), pan == null ? "" : pan, Data.str(d, "tdsCode"), Data.str(d, "sectionRef") == null ? "" : Data.str(d, "sectionRef"),
                    code == null || Data.str(code.data(), "natureCode") == null ? "" : Data.str(code.data(), "natureCode"), Data.str(d, "taxYear"), Data.str(d, "quarter"), Data.str(d, "docDate"), Data.lng(d, "baseMinor"), Data.lng(d, "rateBp"),
                    Data.lng(d, "deductedMinor"), e.currency(), Data.str(d, "receiptNumber") == null ? "" : Data.str(d, "receiptNumber"), Data.str(d, "fiNumber") == null ? "" : Data.str(d, "fiNumber")));
            f.add(ch == null ? "" : Data.str(ch.data(), "challanNo")); f.add(ch == null ? "" : Data.str(ch.data(), "bsrCode")); f.add(ch == null ? "" : Data.str(ch.data(), "depositDate"));
            f.add(Data.str(d, "certificateRef") == null ? "" : Data.str(d, "certificateRef")); f.add(e.status());
            sb.append(String.join(",", f.stream().map(TdsPayableService::cell).toList())).append('\n');
        }
        return sb.toString();
    }
}
