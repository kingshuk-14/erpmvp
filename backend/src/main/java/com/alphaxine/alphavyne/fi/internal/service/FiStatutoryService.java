package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Statutory;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.Hashing;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Statutory workings from configured rules: TCS (FI-127), GST on advance (FI-126), interest and late fee (FI-167), foreign remittance (FI-070), advance and deferred income tax (FI-129). The service has no rate, threshold,
 * section or due date of its own: each is read from the FI_STAT_RULE row, which must be in force on the date and signed off (or fi.statutory.allow_unsigned_rules). A working is arithmetic on integer minor units
 * with half-up rounding. Computing changes nothing; {@link #commit} stores it as an insert-only STATWORK record carrying a hash of its content. Nothing is posted or filed.
 */
@Component
public class FiStatutoryService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final LedgerStore ledger;
    private final Clock clock;

    public FiStatutoryService(RecordStores stores, ConfigApi config, LedgerStore ledger, Clock clock) { this.stores = stores; this.config = config; this.ledger = ledger; this.clock = clock; }

    private RecordStore st() { return stores.of("fi"); }

    // ---- arithmetic -------------------------------------------------------------------------------------------------------------

    static long pct(long base, long bp, long divisorBp) {
        if (divisorBp <= 0) throw new PlatformException.Invalid("The divisor is not positive.");
        return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(divisorBp), 0, RoundingMode.HALF_UP).longValueExact();
    }

    static long roundTo(long amount, long step) {
        if (step <= 1) return amount;
        return BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(step), 0, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(step)).longValueExact();
    }

    private Doc rule(String company, String code, String engine, LocalDate on) {
        if (!config.bool(FiW3Statutory.CFG_ENABLED, company)) throw new PlatformException.Conflict("Statutory workings are switched off (" + FiW3Statutory.CFG_ENABLED + ").");
        Doc r = W3.ref(stores, FiW3Statutory.RULE, code);
        if (r == null || !"ACTIVE".equals(r.status())) throw new PlatformException.Invalid("Statutory rule " + code + " does not exist or is switched off.");
        if (!engine.equals(Data.str(r.data(), "engine"))) throw new PlatformException.Invalid("Rule " + code + " is for " + Data.str(r.data(), "engine") + ", not " + engine + ".");
        String rc = Data.str(r.data(), "companyCode");
        if (rc != null && !rc.equals(company)) throw new PlatformException.Invalid("Rule " + code + " belongs to company code " + rc + ".");
        if (!W3.inForce(r, on)) throw new PlatformException.Conflict("Rule " + code + " is not in force on " + on + ".");
        if (!W3.signed(r) && !config.bool(FiW3Statutory.CFG_ALLOW_UNSIGNED, company))
            throw new PlatformException.Conflict("Rule " + code + " is not signed off by the chartered accountant or tax adviser (name, membership number, date); " + FiW3Statutory.CFG_ALLOW_UNSIGNED + " stays false outside dev and demo.");
        return r;
    }

    private static long need(Doc r, String key) {
        if (r.data().get(key) == null) throw new PlatformException.Conflict("Rule " + r.number() + " has no " + key + ".");
        return Data.lng(r.data(), key);
    }

    private static void positive(long v, String what) { if (v <= 0) throw new PlatformException.Invalid(what + " must be more than zero."); }

    private static Map<String, Object> base(String engine, String company, Doc r, LocalDate on) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("engine", engine); o.put("companyCode", company); o.put("rule", r.number()); o.put("section", Data.str(r.data(), "section")); o.put("date", on.toString());
        o.put("signedOff", W3.signed(r)); o.put("note", "Working only: nothing is posted or filed. The rule row, not the code, holds every rate and threshold.");
        return o;
    }

    private Company co(String company) { return ledger.company(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance.")); }

    // ---- TCS (FI-127) -----------------------------------------------------------------------------------------------------------

    /** TCS on a sale. The cumulative value of the customer in the fiscal year comes from the saved TCS workings (insert-only); tds true with excludesTds on the rule gives no TCS. */
    public Map<String, Object> tcs(String company, String ruleCode, String customer, LocalDate date, long amount, boolean tdsDeducted, boolean altRate) {
        positive(amount, "The amount");
        Doc r = rule(company, ruleCode, "TCS", date);
        Company c = co(company);
        int fy = FiscalCalendar.fiscalYearOf(date, c.fyStartMonth());
        long before = 0;
        for (Doc w : st().list(RecordStore.Query.of(FiW3Statutory.WORK).company(company).data("engine", "TCS").limit(50000)))
            if (customer.equals(Data.str(w.data(), "party")) && ruleCode.equals(Data.str(w.data(), "rule")) && Data.lng(w.data(), "fiscalYear") == fy) before += Data.lng(w.data(), "amount");
        long threshold = Data.lng(r.data(), "thresholdMinor");
        long rate = altRate ? need(r, "rateAltBp") : need(r, "rateBp");
        long taxable = Math.max(0, before + amount - Math.max(before, threshold));
        long tax = roundTo(pct(taxable, rate, 10_000), Math.max(1, Data.lng(r.data(), "roundTo")));
        Map<String, Object> o = base("TCS", company, r, date);
        boolean excl = tdsDeducted && Data.bool(r.data(), "excludesTds");
        if (excl) tax = 0;
        o.put("party", customer); o.put("fiscalYear", (long) fy); o.put("amount", amount); o.put("cumulativeBefore", before); o.put("threshold", threshold); o.put("rateBp", rate);
        o.put("taxableAmount", excl ? 0L : taxable); o.put("tax", tax); o.put("excludedByTds", excl);
        return o;
    }

    // ---- GST on advance (FI-126) ------------------------------------------------------------------------------------------------

    /** Tax on an advance receipt, split into central and state tax (intra-state) or integrated tax; the first half is rounded half up, the second takes the rest so the parts add up. */
    public Map<String, Object> gstAdvance(String company, String ruleCode, LocalDate date, long advance, boolean intraState) {
        positive(advance, "The advance");
        Doc r = rule(company, ruleCode, "GST_ADVANCE", date);
        long rate = need(r, "rateBp");
        boolean incl = Data.bool(r.data(), "taxInclusive");
        long tax = incl ? pct(advance, rate, 10_000 + rate) : pct(advance, rate, 10_000);
        Map<String, Object> o = base("GST_ADVANCE", company, r, date);
        o.put("advance", advance); o.put("rateBp", rate); o.put("taxInclusive", incl); o.put("taxableValue", incl ? advance - tax : advance); o.put("tax", tax); o.put("intraState", intraState);
        if (intraState) { long half = tax / 2; o.put("centralTax", half); o.put("stateTax", tax - half); o.put("integratedTax", 0L); }
        else { o.put("centralTax", 0L); o.put("stateTax", 0L); o.put("integratedTax", tax); }
        return o;
    }

    /** At the invoice: the tax that has already been paid on advances is set off; the rest is payable. Not above the invoice tax. */
    public Map<String, Object> gstAdjust(long invoiceTax, long advanceTaxPaid) {
        if (invoiceTax < 0 || advanceTaxPaid < 0) throw new PlatformException.Invalid("Amounts cannot be negative.");
        long adj = Math.min(invoiceTax, advanceTaxPaid);
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("invoiceTax", invoiceTax); o.put("advanceTaxPaid", advanceTaxPaid); o.put("adjusted", adj); o.put("payableOnInvoice", invoiceTax - adj); o.put("advanceTaxUnadjusted", advanceTaxPaid - adj);
        return o;
    }

    // ---- interest and late fee (FI-167) -----------------------------------------------------------------------------------------

    public Map<String, Object> lateInterest(String company, String ruleCode, long principal, LocalDate due, LocalDate paid, boolean withFee) {
        positive(principal, "The principal");
        if (paid.isBefore(due)) throw new PlatformException.Invalid("The payment date is before the due date; nothing is late.");
        Doc r = rule(company, ruleCode, "LATE_INTEREST", due);
        long grace = Data.lng(r.data(), "graceDays");
        long days = Math.max(0, ChronoUnit.DAYS.between(due, paid) - grace);
        String period = Data.str(r.data(), "period");
        long rate = need(r, "rateBp");
        long interest;
        long periods;
        if ("MONTH".equals(period)) {
            LocalDate from = due.plusDays(grace);
            long full = ChronoUnit.MONTHS.between(from, paid);
            boolean part = !from.plusMonths(full).equals(paid);
            String conv = Data.str(r.data(), "monthConvention");
            if (!"PART_IS_FULL".equals(conv) && !"COMPLETE_ONLY".equals(conv)) throw new PlatformException.Conflict("Rule " + ruleCode + " needs monthConvention PART_IS_FULL or COMPLETE_ONLY.");
            periods = days == 0 ? 0 : full + ("PART_IS_FULL".equals(conv) && part ? 1 : 0);
            interest = pct(principal * 1, rate * periods, 10_000);
        } else if ("YEAR_DAILY".equals(period)) {
            long basis = need(r, "dayBasis");
            periods = days;
            interest = BigDecimal.valueOf(principal).multiply(BigDecimal.valueOf(rate)).multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(10_000).multiply(BigDecimal.valueOf(basis)), 0, RoundingMode.HALF_UP).longValueExact();
        } else throw new PlatformException.Conflict("Rule " + ruleCode + " needs period MONTH or YEAR_DAILY.");
        long fee = 0;
        if (withFee) {
            fee = Data.lng(r.data(), "feePerDayMinor") * days;
            long cap = Data.lng(r.data(), "feeCapMinor");
            if (cap > 0) fee = Math.min(fee, cap);
        }
        Map<String, Object> o = base("LATE_INTEREST", company, r, due);
        o.put("principal", principal); o.put("dueDate", due.toString()); o.put("paidDate", paid.toString()); o.put("daysLate", days); o.put("graceDays", grace); o.put("periods", periods); o.put("rateBp", rate); o.put("period", period);
        o.put("interest", interest); o.put("lateFee", fee); o.put("total", interest + fee);
        return o;
    }

    // ---- foreign remittance (FI-070) --------------------------------------------------------------------------------------------

    /** Workings for a payment to a non-resident: tax on the remittance and whether the threshold needs the CA certificate. The forms themselves are not generated or filed. */
    public Map<String, Object> remittance(String company, String ruleCode, LocalDate date, long amount, String beneficiary, String country, String purposeCode) {
        positive(amount, "The remittance");
        if (beneficiary == null || beneficiary.isBlank() || country == null || country.isBlank()) throw new PlatformException.Invalid("The beneficiary and the country are needed.");
        Doc r = rule(company, ruleCode, "REMITTANCE", date);
        long rate = need(r, "rateBp");
        boolean gross = Data.bool(r.data(), "grossUp");
        long tax = gross ? pct(amount, rate, 10_000 - rate) : pct(amount, rate, 10_000);
        if (gross && rate >= 10_000) throw new PlatformException.Conflict("A gross-up rate of 100 percent or more cannot be applied.");
        tax = roundTo(tax, Math.max(1, Data.lng(r.data(), "roundTo")));
        long threshold = Data.lng(r.data(), "thresholdMinor");
        Map<String, Object> o = base("REMITTANCE", company, r, date);
        o.put("beneficiary", beneficiary); o.put("country", country); o.put("purposeCode", purposeCode == null ? "" : purposeCode); o.put("amount", amount); o.put("rateBp", rate); o.put("grossUp", gross);
        o.put("tax", tax); o.put("netToBeneficiary", gross ? amount : amount - tax); o.put("totalCostToPayer", gross ? amount + tax : amount); o.put("threshold", threshold); o.put("caCertificateRequired", threshold > 0 && amount > threshold);
        return o;
    }

    // ---- income tax (FI-129) ----------------------------------------------------------------------------------------------------

    /** Advance tax instalments: the cumulative share due at each date of the rule, less what has been paid. */
    public Map<String, Object> advanceTax(String company, String ruleCode, int fiscalYear, long estimatedTax, long paidToDate, LocalDate asOf) {
        if (estimatedTax < 0 || paidToDate < 0) throw new PlatformException.Invalid("Amounts cannot be negative.");
        Company c = co(company);
        LocalDate fyStart = FiscalCalendar.firstDay(fiscalYear, c.fyStartMonth());
        Doc r = rule(company, ruleCode, "ADVANCE_TAX", fyStart);
        String spec = Data.str(r.data(), "installments");
        if (spec == null || spec.isBlank()) throw new PlatformException.Conflict("Rule " + ruleCode + " has no installments.");
        List<Map<String, Object>> rows = new ArrayList<>();
        long dueAsOf = 0, prevBp = -1;
        for (String part : spec.split(",")) {
            String[] kv = part.trim().split(":");
            if (kv.length != 2) throw new PlatformException.Conflict("Installment \"" + part + "\" must be MM-DD:basisPoints.");
            String[] md = kv[0].split("-");
            int month = Integer.parseInt(md[0]), day = Integer.parseInt(md[1]);
            LocalDate d = LocalDate.of(month >= c.fyStartMonth() ? fiscalYear : fiscalYear + 1, month, day);
            long cum = Long.parseLong(kv[1].trim());
            if (cum < prevBp || cum > 10_000) throw new PlatformException.Conflict("Installment shares must not fall and cannot exceed 10000.");
            prevBp = cum;
            long cumAmt = pct(estimatedTax, cum, 10_000);
            if (!d.isAfter(asOf)) dueAsOf = cumAmt;
            rows.add(Data.mapOf("dueDate", d.toString(), "cumulativeBp", cum, "cumulativeDue", cumAmt));
        }
        Map<String, Object> o = base("ADVANCE_TAX", company, r, fyStart);
        o.put("fiscalYear", (long) fiscalYear); o.put("estimatedTax", estimatedTax); o.put("installments", rows); o.put("asOf", asOf.toString()); o.put("dueByAsOf", dueAsOf); o.put("paid", paidToDate); o.put("shortfall", Math.max(0, dueAsOf - paidToDate));
        return o;
    }

    /** Deferred tax on temporary differences: rows (description, carrying, taxBase, kind ASSET or LIABILITY). Taxable differences on assets and deductible differences on liabilities give a liability or an asset respectively. */
    public Map<String, Object> deferredTax(String company, String ruleCode, LocalDate asOf, List<Map<String, Object>> items) {
        if (items == null || items.isEmpty()) throw new PlatformException.Invalid("At least one item is needed.");
        Doc r = rule(company, ruleCode, "DEFERRED_TAX", asOf);
        long rate = need(r, "rateBp"), dta = 0, dtl = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> i : items) {
            String kind = Data.str(i, "kind");
            if (!"ASSET".equals(kind) && !"LIABILITY".equals(kind)) throw new PlatformException.Invalid("Item kind is ASSET or LIABILITY.");
            long carrying = Data.lng(i, "carrying"), taxBase = Data.lng(i, "taxBase");
            long diff = "ASSET".equals(kind) ? carrying - taxBase : taxBase - carrying;   // positive: taxable temporary difference
            long tax = pct(Math.abs(diff), rate, 10_000);
            if (diff > 0) dtl += tax; else if (diff < 0) dta += tax;
            rows.add(Data.mapOf("description", Data.str(i, "description"), "kind", kind, "carrying", carrying, "taxBase", taxBase, "temporaryDifference", diff, "deferredTax", diff > 0 ? tax : -tax));
        }
        Map<String, Object> o = base("DEFERRED_TAX", company, r, asOf);
        o.put("rateBp", rate); o.put("items", rows); o.put("deferredTaxLiability", dtl); o.put("deferredTaxAsset", dta); o.put("net", dtl - dta);
        o.put("limitation", "Recognition of an asset (probable future profit), offsetting and the minimum alternate tax credit are not built; they need the tax adviser.");
        return o;
    }

    // ---- saved workings ---------------------------------------------------------------------------------------------------------

    @org.springframework.transaction.annotation.Transactional
    @SuppressWarnings("unchecked")
    public Doc commit(Map<String, Object> working, Principal by) {
        String company = Data.str(working, "companyCode"), engine = Data.str(working, "engine");
        if (company == null || engine == null || !FiW3Statutory.ENGINES.contains(engine)) throw new PlatformException.Invalid("The working is not a statutory working.");
        if (!config.bool(FiW3Statutory.CFG_ENABLED, company)) throw new PlatformException.Conflict("Statutory workings are switched off (" + FiW3Statutory.CFG_ENABLED + ").");
        if (Data.str(working, "reference") == null || Data.str(working, "reference").isBlank()) throw new PlatformException.Invalid("A saved working needs the reference of the document it belongs to.");
        Map<String, Object> d = new LinkedHashMap<>(working);
        String content = String.valueOf(new java.util.TreeMap<>(d));
        d.put("sha256", Hashing.sha256(content));
        String number = "SW-" + engine + "-" + d.get("sha256").toString().substring(0, 16);
        var existing = st().find(FiW3Statutory.WORK, number);
        if (existing.isPresent()) return existing.get();
        var now = clock.instant();
        LocalDate date = LocalDate.parse(Data.str(working, "date"));
        long amount = Data.lng(working, "tax") != 0 ? Data.lng(working, "tax") : Data.lng(working, "total");
        return st().insert(new Doc(0, FiW3Statutory.WORK, number, company, "SAVED", null, date, null, amount, d, by.username(), now, by.username(), now, 0));
    }

    public List<Doc> list(String company, String engine) {
        RecordStore.Query q = RecordStore.Query.of(FiW3Statutory.WORK).company(company).limit(2000);
        if (engine != null && !engine.isBlank()) q = q.data("engine", engine);
        return st().list(q);
    }
}
