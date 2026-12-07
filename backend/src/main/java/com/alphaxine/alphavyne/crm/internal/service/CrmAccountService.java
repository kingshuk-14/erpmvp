package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.config.CrmConfigKeys;
import com.alphaxine.alphavyne.fi.api.ReceivablesApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Account hierarchies (CRM-002) and churn / renewal risk (CRM-006). A hierarchy is a set of ACCOUNT_LINK documents (parent, child, relationship); a child has at most one
 * active parent and a cycle is refused. The group view adds up the open pipeline, open tickets and receivables of an account and everything below it, each part limited to
 * what the caller may see. Churn risk is a transparent points table (every weight is configuration) over signals the system holds; it explains each point and is not a
 * trained model: a model behind the same answer needs approval A-301.
 */
@Service
public class CrmAccountService {
    private final DocEngine engine;
    private final AccountLinkRules links;
    private final ConfigApi config;
    private final ReceivablesApi receivables;
    private final Clock clock;

    public CrmAccountService(DocEngine engine, AccountLinkRules links, ConfigApi config, ReceivablesApi receivables, Clock clock) {
        this.engine = engine; this.links = links; this.config = config; this.receivables = receivables; this.clock = clock;
    }

    // ---- hierarchy ----------------------------------------------------------------------------------------------------------------------------

    private List<String> ancestors(String a) { return links.ancestors(a); }
    private List<Map<String, Object>> tree(String a) { return links.tree(a); }

    /** The group view: position in the hierarchy and, per account and in total, open pipeline, open tickets and (with a company code) the receivable balance. */
    public Map<String, Object> group(String account, String company, Principal by) {
        List<String> ancestors = ancestors(account);
        String top = ancestors.isEmpty() ? account : ancestors.get(ancestors.size() - 1);
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, long[]> pipelineByCurrency = new LinkedHashMap<>();
        long tickets = 0, receivable = 0;
        boolean canRec = company != null && !company.isBlank() && by.has("fi.open_item.read") && by.canAccess(Principal.SCOPE_COMPANY_CODE, company);
        for (Map<String, Object> n : tree(account)) {
            String a = (String) n.get("account");
            long openOpps = 0, openAmount = 0, openTickets = 0;
            String cur = null;
            if (by.has("crm.opportunity.read")) for (Doc o : engine.list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).partner(a).status("OPEN").limit(1000), by)) {
                openOpps++; openAmount += o.amount(); cur = Data.str(o.data(), "currency");
                pipelineByCurrency.computeIfAbsent(cur == null ? "?" : cur, k -> new long[2])[0] += o.amount();
                pipelineByCurrency.get(cur == null ? "?" : cur)[1]++;
            }
            if (by.has("crm.ticket.read")) for (String st : new String[] {"OPEN", "IN_PROGRESS"}) openTickets += engine.list("crm", CrmDocTypes.TICKET, RecordStore.Query.of(CrmDocTypes.TICKET).partner(a).status(st).limit(1000), by).size();
            tickets += openTickets;
            Map<String, Object> row = new LinkedHashMap<>(n);
            row.put("openOpportunities", openOpps); row.put("openPipeline", openAmount); row.put("openTickets", openTickets);
            if (canRec) { long b = receivables.openBalanceLocal(company, a); row.put("receivableBalance", b); receivable += b; }
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("account", account); out.put("ancestors", ancestors); out.put("topAccount", top); out.put("accounts", rows);
        out.put("totals", Data.mapOf("accounts", (long) rows.size(), "openTickets", tickets, "receivableBalance", canRec ? receivable : null,
                "openPipelineByCurrency", pipelineByCurrency.entrySet().stream().map(e -> Data.mapOf("currency", e.getKey(), "amount", e.getValue()[0], "count", e.getValue()[1])).toList()));
        return out;
    }

    // ---- churn and renewal risk ---------------------------------------------------------------------------------------------------------------

    private long pts(String key) { return config.number(CrmConfigKeys.CH_PREFIX + key, null); }

    /** Risk score 0..100 from configured points, with the evidence for each point. A leading explanation, not a prediction by a trained model. */
    public Map<String, Object> churnRisk(String customer, String company, Principal by) {
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> reasons = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        long score = 0;
        // quiet account
        if (by.has("crm.activity.read")) {
            LocalDate last = null;
            for (Doc a : engine.list("crm", CrmDocTypes.ACTIVITY, RecordStore.Query.of(CrmDocTypes.ACTIVITY).status("DONE").data("relatedNumber", customer).limit(500), by)) {
                if (!"CUSTOMER".equals(Data.str(a.data(), "relatedKind"))) continue;
                LocalDate d = a.updatedAt().atZone(ZoneOffset.UTC).toLocalDate();
                if (last == null || d.isAfter(last)) last = d;
            }
            long limit = config.number(CrmConfigKeys.CH_INACTIVE_DAYS, null);
            if (last == null || ChronoUnit.DAYS.between(last, today) > limit) { score += pts("quiet"); reasons.add(Data.mapOf("rule", last == null ? "no completed activity on the account" : "no completed activity for " + ChronoUnit.DAYS.between(last, today) + " days (limit " + limit + ")", "points", pts("quiet"))); }
        } else notes.add("Activities are not visible to you, so the quiet-account signal was skipped.");
        // service tickets
        if (by.has("crm.ticket.read")) {
            long hot = 0;
            for (String st : new String[] {"OPEN", "IN_PROGRESS"}) for (Doc t : engine.list("crm", CrmDocTypes.TICKET, RecordStore.Query.of(CrmDocTypes.TICKET).partner(customer).status(st).limit(500), by)) if ("HIGH".equals(Data.str(t.data(), "priority")) || "CRITICAL".equals(Data.str(t.data(), "priority"))) hot++;
            if (hot > 0) { score += pts("tickets"); reasons.add(Data.mapOf("rule", hot + " open high or critical service ticket(s)", "points", pts("tickets"))); }
        } else notes.add("Tickets are not visible to you, so the ticket signal was skipped.");
        // lost opportunity with nothing open
        if (by.has("crm.opportunity.read")) {
            boolean open = !engine.list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).partner(customer).status("OPEN").limit(5), by).isEmpty();
            long lost = 0;
            for (Doc o : engine.list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).partner(customer).status("LOST").limit(500), by)) if (ChronoUnit.DAYS.between(o.updatedAt().atZone(ZoneOffset.UTC).toLocalDate(), today) <= 180) lost++;
            if (!open && lost > 0) { score += pts("lost"); reasons.add(Data.mapOf("rule", lost + " opportunity(ies) lost in the last 180 days and none open", "points", pts("lost"))); }
        }
        // overdue invoices
        if (company != null && !company.isBlank() && by.has("fi.open_item.read") && by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) {
            long limit = config.number(CrmConfigKeys.CH_OVERDUE_DAYS, null), overdue = 0;
            for (ReceivablesApi.Receivable r : receivables.open(company, customer)) if (r.amount() > 0 && r.residual() > 0 && ChronoUnit.DAYS.between(r.itemDate(), today) > limit) overdue++;
            if (overdue > 0) { score += pts("overdue"); reasons.add(Data.mapOf("rule", overdue + " open invoice(s) older than " + limit + " days", "points", pts("overdue"))); }
        } else notes.add("No company code (or no receivables access): the overdue-invoice signal was skipped.");
        // buying and renewal (Sales documents; skipped when the caller may not read them)
        try {
            LocalDate lastOrder = null;
            for (Doc o : engine.list("sd", "ORDER", RecordStore.Query.of("ORDER").partner(customer).limit(2000), by)) if (!"CANCELLED".equals(o.status()) && !"DRAFT".equals(o.status()) && (lastOrder == null || o.docDate().isAfter(lastOrder))) lastOrder = o.docDate();
            long limit = config.number(CrmConfigKeys.CH_NO_ORDER_DAYS, null);
            if (lastOrder != null && ChronoUnit.DAYS.between(lastOrder, today) > limit) { score += pts("no_order"); reasons.add(Data.mapOf("rule", "last sales order " + lastOrder + ", " + ChronoUnit.DAYS.between(lastOrder, today) + " days ago (limit " + limit + ")", "points", pts("no_order"))); }
        } catch (PlatformException e) { notes.add("Sales orders are not visible to you, so the buying signal was skipped."); }
        try {
            long window = config.number(CrmConfigKeys.CH_RENEWAL_DAYS, null);
            for (Doc s : engine.list("sd", "SUBSCRIPTION", RecordStore.Query.of("SUBSCRIPTION").partner(customer).limit(500), by)) {
                String end = Data.str(s.data(), "endDate");
                boolean ending = end != null && !end.isBlank() && ("ACTIVE".equals(s.status()) || "ENDED".equals(s.status())) && !LocalDate.parse(end).isBefore(today) && ChronoUnit.DAYS.between(today, LocalDate.parse(end)) <= window;
                if (ending || "SUSPENDED".equals(s.status())) { score += pts("renewal"); reasons.add(Data.mapOf("rule", "recurring plan " + s.number() + (ending ? " ends " + end + " (within " + window + " days)" : " is suspended"), "points", pts("renewal"))); break; }
            }
        } catch (PlatformException e) { notes.add("Recurring plans are not visible to you, so the renewal signal was skipped."); }
        score = Math.max(0, Math.min(100, score));
        String band = score >= config.number(CrmConfigKeys.CH_HIGH, null) ? "HIGH" : score >= config.number(CrmConfigKeys.CH_MEDIUM, null) ? "MEDIUM" : "LOW";
        notes.add("Points come from the configured table (Admin Console, Configuration items crm.churn.*); this is not a trained model.");
        return Data.mapOf("customer", customer, "score", score, "band", band, "reasons", reasons, "notes", notes);
    }
}
