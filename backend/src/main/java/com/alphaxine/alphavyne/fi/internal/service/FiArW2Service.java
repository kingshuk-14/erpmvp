package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-088 interest on overdue customer items: simple interest per item on its open amount for the days past its due date (after the grace days), at the annual rate and day basis of the configuration. The rate
 * and the basis are policy and ship unset, so nothing is computed until the owner sets them. The computation changes nothing; an invoice for the interest is only created as a DRAFT customer invoice
 * (FI-076) on request, to be reviewed and posted by a person. Items in a foreign currency are listed apart, not computed.
 */
@Service
public class FiArW2Service {
    private final SubledgerService subledger;
    private final CashApplicationService cash;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final RecordStores stores;
    private final com.alphaxine.alphavyne.fi.internal.store.LedgerStore store;
    private final LedgerService ledger;

    public FiArW2Service(SubledgerService subledger, CashApplicationService cash, ConfigApi config, OrgDirectory org, RecordStores stores, com.alphaxine.alphavyne.fi.internal.store.LedgerStore store, LedgerService ledger) {
        this.subledger = subledger; this.cash = cash; this.config = config; this.org = org; this.stores = stores; this.store = store; this.ledger = ledger;
    }

    // ---- FI-050 expected credit loss ----------------------------------------------------------------------------------------------------

    /**
     * The loss allowance the provision matrix asks for: the open amount of every customer item (company currency) by days past its due date, times the rate of the matrix row that covers those days. An item no
     * row covers is listed and the total is flagged incomplete (posting is refused). Nothing is posted here.
     */
    public Map<String, Object> ecl(String company, LocalDate asOf) {
        if (asOf == null) throw new PlatformException.Invalid("Give the as-of date.");
        String local = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
        List<Doc> matrix = new ArrayList<>();
        for (Doc r : stores.of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + FiW2.ECL_RATE).status("ACTIVE").limit(2000))) if (company.equals(Data.str(r.data(), "companyCode"))) matrix.add(r);
        if (matrix.isEmpty()) throw new PlatformException.Invalid("There is no provision matrix for company " + company + " (FI_ECL_RATE); the rates are an accounting policy and none ship.");
        Map<String, long[]> byRow = new java.util.TreeMap<>();   // row code -> {open, provision, items}
        List<Map<String, Object>> unrated = new ArrayList<>();
        long open = 0, provision = 0;
        for (OpenItem i : subledger.openItems(company, "AR", null, true)) {
            if (i.residualTxn() <= 0 || !i.currency().equals(local)) continue;
            long days = Math.max(0, ChronoUnit.DAYS.between(cash.dueDate(company, i), asOf));
            Doc row = null;
            for (Doc r : matrix) if (days >= Math.max(0, Data.lng(r.data(), "daysFrom")) && days <= Data.lng(r.data(), "daysTo")) { row = r; break; }
            open += i.residualLocal();
            if (row == null) { unrated.add(Data.mapOf("customer", i.partnerId(), "document", i.entryNumber(), "daysPastDue", days, "open", i.residualLocal())); continue; }
            long p = BigDecimal.valueOf(i.residualLocal()).multiply(BigDecimal.valueOf(Data.lng(row.data(), "rateBp"))).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact();
            long[] agg = byRow.computeIfAbsent(row.number(), k -> new long[3]);
            agg[0] += i.residualLocal(); agg[1] += p; agg[2]++;
            provision += p;
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc r : matrix) { long[] a = byRow.getOrDefault(r.number(), new long[3]); rows.add(Data.mapOf("row", r.number(), "daysFrom", Data.lng(r.data(), "daysFrom"), "daysTo", Data.lng(r.data(), "daysTo"), "rateBp", Data.lng(r.data(), "rateBp"), "items", a[2], "open", a[0], "provision", a[1])); }
        String allowance = config.string(FiW2.CFG_ECL_ALLOWANCE, company);
        long booked = 0;
        if (allowance != null && !allowance.isBlank()) { var b = store.balances(company, com.alphaxine.alphavyne.fi.internal.domain.Ledger.IND_AS, null, null).get(allowance); if (b != null) booked = b.credit() - b.debit(); }
        return Data.mapOf("companyCode", company, "asOf", asOf.toString(), "rows", rows, "openTotal", open, "provisionRequired", provision, "allowanceBooked", booked, "trueUp", provision - booked, "unrated", unrated, "complete", unrated.isEmpty(),
                "note", "The allowance account is read from fi.ecl.allowance_account. Items in a foreign currency are not included. The matrix rates are the owner's accounting policy.");
    }

    /** Posts the difference between the allowance required and the allowance booked as a journal (expense / allowance), or the release when negative. Needs fi.ecl.enabled, both accounts, a complete matrix. */
    public String postEcl(String company, LocalDate asOf, String user) {
        if (!config.bool(FiW2.CFG_ECL_ENABLED, company)) throw new PlatformException.Conflict("Posting the loss allowance is switched off (fi.ecl.enabled).");
        String expense = config.string(FiW2.CFG_ECL_EXPENSE, company), allowance = config.string(FiW2.CFG_ECL_ALLOWANCE, company);
        if (expense == null || expense.isBlank() || allowance == null || allowance.isBlank()) throw new PlatformException.Invalid("Set the expense account and the allowance account (" + FiW2.CFG_ECL_EXPENSE + ", " + FiW2.CFG_ECL_ALLOWANCE + ") first.");
        Map<String, Object> r = ecl(company, asOf);
        if (!Boolean.TRUE.equals(r.get("complete"))) throw new PlatformException.Invalid("Some open items fall in no row of the provision matrix; complete the matrix first.");
        long diff = ((Number) r.get("trueUp")).longValue();
        if (diff == 0) throw new PlatformException.Conflict("The allowance already equals the provision required; nothing to post.");
        long a = Math.abs(diff);
        String text = "Expected credit loss allowance true-up as of " + asOf;
        var lines = diff > 0 ? List.of(new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine(expense, a, 0L, text), new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine(allowance, 0L, a, text))
                : List.of(new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine(allowance, a, 0L, text), new com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine(expense, 0L, a, text));
        return ledger.post(new com.alphaxine.alphavyne.fi.internal.domain.Draft(company, asOf, com.alphaxine.alphavyne.fi.internal.domain.EntryType.STANDARD, com.alphaxine.alphavyne.fi.internal.domain.EntryScope.ALL, text, "ECL " + asOf, lines, null), user).number();
    }


    public Map<String, Object> overdueInterest(String company, LocalDate asOf, String customer) {
        if (asOf == null) throw new PlatformException.Invalid("Give the as-of date.");
        long bp = config.number(FiW2.CFG_OVERDUE_BP, company), basis = config.number(FiW2.CFG_OVERDUE_BASIS, company), grace = Math.max(0, config.number(FiW2.CFG_OVERDUE_GRACE, company));
        if (bp <= 0 || basis <= 0) throw new PlatformException.Invalid("The interest rate (" + FiW2.CFG_OVERDUE_BP + ") and the day basis (" + FiW2.CFG_OVERDUE_BASIS + ") are not set; the computation is refused until the owner sets them.");
        String local = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
        Map<String, Long> byCustomer = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>(), foreign = new ArrayList<>();
        long total = 0;
        for (OpenItem i : subledger.openItems(company, "AR", customer == null || customer.isBlank() ? null : customer, true)) {
            if (i.residualTxn() <= 0) continue;
            LocalDate due = cash.dueDate(company, i);
            long days = ChronoUnit.DAYS.between(due, asOf) - grace;
            if (days <= 0) continue;
            if (!i.currency().equals(local)) { foreign.add(Data.mapOf("customer", i.partnerId(), "document", i.entryNumber(), "currency", i.currency(), "open", i.residualTxn(), "daysOverdue", days)); continue; }
            long interest = BigDecimal.valueOf(i.residualLocal()).multiply(BigDecimal.valueOf(bp)).multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(10_000L * basis), 0, RoundingMode.HALF_UP).longValueExact();
            if (interest <= 0) continue;
            rows.add(Data.mapOf("customer", i.partnerId(), "document", i.entryNumber(), "dueDate", due.toString(), "daysOverdue", days, "open", i.residualLocal(), "interest", interest));
            byCustomer.merge(i.partnerId(), interest, Long::sum);
            total += interest;
        }
        return Data.mapOf("companyCode", company, "asOf", asOf.toString(), "annualBp", bp, "dayBasis", basis, "graceDays", grace, "rows", rows, "interestByCustomer", byCustomer, "total", total, "foreignCurrencyItemsNotComputed", foreign,
                "note", "Simple interest on the open amount of each overdue item; nothing is posted. Whether interest may be charged to a customer is a commercial and contractual matter: create invoices only where the contract allows.");
    }

    /** Draft customer invoices (one per customer, category named by the caller) for the interest computed as of the date. Needs fi.ar.manual_invoice_enabled. */
    public List<String> createInterestInvoices(String company, LocalDate asOf, String customer, String category, DocEngine engine, Principal by) {
        if (category == null || category.isBlank()) throw new PlatformException.Invalid("Name the income category of the interest (a FI_INCOME_CATEGORY record).");
        Map<String, Object> r = overdueInterest(company, asOf, customer);
        @SuppressWarnings("unchecked") Map<String, Long> byCustomer = (Map<String, Long>) r.get("interestByCustomer");
        if (byCustomer.isEmpty()) throw new PlatformException.Conflict("No customer has interest due as of " + asOf + ".");
        List<String> created = new ArrayList<>();
        for (var e : byCustomer.entrySet()) {
            Doc d = engine.create("fi", FiW2.CUSTINVOICE, Data.mapOf("companyCode", company, "customer", e.getKey(), "docDate", asOf.toString(), "currency", org.companyCurrency(company).orElseThrow(), "reference", "Interest on overdue items as of " + asOf, "taxTreatment", "OUT_OF_SCOPE"),
                    List.of(Data.mapOf("category", category, "description", "Interest on overdue items as of " + asOf + " at " + r.get("annualBp") + " basis points a year", "net", e.getValue())), by);
            created.add(d.number());
        }
        return created;
    }
}
