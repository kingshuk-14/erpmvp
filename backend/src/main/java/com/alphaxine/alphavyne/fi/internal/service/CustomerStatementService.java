package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-003: customer account statement (read-only; structure and arithmetic only, no letter text, interest or fee). Balance forward: opening balance (every
 * item dated before the period), the items of the period with a running balance, the closing balance; plus the open items with days overdue, the dunning
 * blocks that apply, and the customer's ageing buckets. Amounts are in the company currency (the ledger amount of each item). Clearing never changes the
 * balance (it only pairs items), so the closing balance equals the sum of the residuals of the open items when the period ends today or later; the statement
 * reports that check. Open items always show the state of clearing today.
 */
@Service
public class CustomerStatementService {
    private final SubledgerService subledger;
    private final CashApplicationService cash;
    private final ConfigApi config;
    private final OrgDirectory org;

    public CustomerStatementService(SubledgerService subledger, CashApplicationService cash, ConfigApi config, OrgDirectory org) {
        this.subledger = subledger;
        this.cash = cash;
        this.config = config;
        this.org = org;
    }

    public Map<String, Object> statement(String company, String customer, LocalDate from, LocalDate to) {
        if (customer == null || customer.isBlank()) throw new PlatformException.Invalid("Give the customer.");
        if (to == null) throw new PlatformException.Invalid("Give the statement date (to).");
        if (from != null && from.isAfter(to)) throw new PlatformException.Invalid("The start date is after the statement date.");
        String currency = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
        long terms = config.number(FiConfigKeys.AR_TERMS_DAYS, company);
        List<OpenItem> all = subledger.openItems(company, "AR", customer, false).stream().filter(i -> !i.itemDate().isAfter(to))
                .sorted(Comparator.comparing(OpenItem::itemDate).thenComparingLong(OpenItem::id)).toList();
        Map<String, String> customerBlocks = cash.customerBlocks(to), itemBlocks = cash.itemBlocks(to);
        String customerBlock = customerBlocks.get(customer);
        long opening = 0, running;
        List<Map<String, Object>> lines = new ArrayList<>();
        for (OpenItem i : all) if (from != null && i.itemDate().isBefore(from)) opening += i.amountLocal();
        running = opening;
        long debits = 0, credits = 0;
        for (OpenItem i : all) {
            if (from != null && i.itemDate().isBefore(from)) continue;
            running += i.amountLocal();
            if (i.amountLocal() >= 0) debits += i.amountLocal(); else credits += i.amountLocal();
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("date", i.itemDate().toString()); l.put("document", i.entryNumber()); l.put("kind", i.amountLocal() >= 0 ? "DEBIT" : "CREDIT");
            l.put("currency", i.currency()); l.put("amountTxn", i.amountTxn()); l.put("amount", i.amountLocal()); l.put("balance", running); l.put("status", i.status());
            lines.add(l);
        }
        List<String> labels = new ArrayList<>(List.of("Not due", "1-30 days", "31-60 days", "61-90 days", "Over 90 days"));
        long[] buckets = new long[labels.size()];
        long openTotal = 0, overdue = 0, blockedAmount = 0, creditsOpen = 0;
        List<Map<String, Object>> open = new ArrayList<>();
        for (OpenItem i : all) {
            if (!i.open()) continue;
            long residual = i.residualLocal();
            openTotal += residual;
            String why = customerBlock != null ? customerBlock : itemBlocks.get(CashApplicationService.blockKey(i));
            long over = residual > 0 ? ChronoUnit.DAYS.between(i.itemDate().plusDays(terms), to) : 0;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("date", i.itemDate().toString()); o.put("document", i.entryNumber()); o.put("currency", i.currency()); o.put("amount", i.amountLocal()); o.put("residual", residual);
            o.put("dueDate", residual > 0 ? i.itemDate().plusDays(terms).toString() : null); o.put("daysOverdue", Math.max(over, 0)); o.put("dunningBlocked", why != null); o.put("blockReason", why);
            open.add(o);
            if (residual <= 0) { creditsOpen += residual; continue; }
            if (over > 0) overdue += residual;
            if (why != null) blockedAmount += residual;
            int b = over <= 0 ? 0 : over <= 30 ? 1 : over <= 60 ? 2 : over <= 90 ? 3 : 4;
            buckets[b] += residual;
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("companyCode", company); res.put("customer", customer); res.put("currency", currency); res.put("from", from == null ? null : from.toString()); res.put("to", to.toString()); res.put("termsDays", terms);
        res.put("openingBalance", opening); res.put("lines", lines); res.put("totalDebits", debits); res.put("totalCredits", credits); res.put("closingBalance", running);
        res.put("openItems", open); res.put("openItemsTotal", openTotal); res.put("overdueAmount", overdue); res.put("unappliedCredits", creditsOpen);
        res.put("buckets", labels); res.put("bucketAmounts", java.util.Arrays.stream(buckets).boxed().toList());
        res.put("customerDunningBlock", customerBlock); res.put("dunningBlockedAmount", blockedAmount);
        // clearing pairs items without changing the balance, so the two totals agree once the period reaches today
        res.put("reconciled", to.isBefore(LocalDate.now()) ? null : running == openTotal);
        return res;
    }
}
