package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmPermissions;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.PartnerRegistry;
import com.alphaxine.alphavyne.fi.api.ReceivablesApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SalesApi;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cross-document CRM flows (lead conversion, hand-off to Sales) and read models (forecast, SLA overview, campaign response, customer 360). Everything runs as the calling user. */
@Service
public class CrmFlows {
    private final DocEngine engine;
    private final CrmRules rules;
    private final SalesApi sales;
    private final ReceivablesApi receivables;
    private final PartnerRegistry partners;
    private final ConfigApi config;

    public CrmFlows(DocEngine engine, CrmRules rules, SalesApi sales, ReceivablesApi receivables) { this(engine, rules, sales, receivables, null, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public CrmFlows(DocEngine engine, CrmRules rules, SalesApi sales, ReceivablesApi receivables, PartnerRegistry partners, ConfigApi config) {
        this.engine = engine;
        this.rules = rules;
        this.sales = sales;
        this.receivables = receivables;
        this.partners = partners;
        this.config = config;
    }

    /** CRM-014: with crm.lead.create_customer_enabled on, a lead converted without a customer gets one created from its organisation (or name), country, e-mail and phone; the new customer is then used on the opportunity and the contact. */
    private String customerFor(ConvertRequest r, Doc lead, Principal by) {
        if (r.customer() != null && !r.customer().isBlank()) return r.customer();
        if (config == null || partners == null || !config.bool(CrmW1.CFG_CREATE_ACCOUNT, null)) return null;
        if (!by.has(CrmW1.P_CREATE_CUSTOMER)) throw new PlatformException.Forbidden("Creating the customer while converting a lead needs the permission " + CrmW1.P_CREATE_CUSTOMER + ".");
        String name = Data.str(lead.data(), "organisation") != null ? Data.str(lead.data(), "organisation") : Data.str(lead.data(), "name");
        String country = Data.str(lead.data(), "country");
        return partners.createCustomer(name, country == null || country.isBlank() ? null : country.trim().toUpperCase(java.util.Locale.ROOT), Data.str(lead.data(), "email"), Data.str(lead.data(), "phone"), by.username());
    }

    public record ConvertRequest(String lead, String customer, String opportunityName, String stage, String currency, String expectedClose) {}

    /** Creates an opportunity and a contact from the lead and marks the lead converted. */
    @Transactional
    public Map<String, Object> convertLead(ConvertRequest r, Principal by) {
        Doc lead = engine.get("crm", CrmDocTypes.LEAD, r.lead(), by);
        if (!List.of("NEW", "QUALIFIED").contains(lead.status())) throw new PlatformException.Conflict("Lead " + lead.number() + " is " + lead.status() + "; only a new or qualified lead can be converted.");
        String customer = customerFor(r, lead, by);
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("name", r.opportunityName() == null || r.opportunityName().isBlank() ? (Data.str(lead.data(), "organisation") != null ? Data.str(lead.data(), "organisation") : Data.str(lead.data(), "name")) + " opportunity" : r.opportunityName());
        if (customer != null && !customer.isBlank()) o.put("customer", customer);
        if (config != null && config.bool(CrmW1.CFG_CREATE_ACCOUNT, null) && Data.str(lead.data(), "owner") != null) o.put("owner", Data.str(lead.data(), "owner"));
        o.put("lead", lead.number()); o.put("stage", r.stage()); o.put("currency", r.currency() == null || r.currency().isBlank() ? "INR" : r.currency());
        if (r.expectedClose() != null && !r.expectedClose().isBlank()) o.put("expectedClose", r.expectedClose());
        if (lead.data().get("estimatedValue") != null) o.put("estimatedValue", lead.data().get("estimatedValue"));
        Doc opp = engine.create("crm", CrmDocTypes.OPPORTUNITY, o, null, by);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", Data.str(lead.data(), "name")); c.put("lead", lead.number());
        for (String k : new String[] {"email", "phone"}) if (Data.str(lead.data(), k) != null) c.put(k, Data.str(lead.data(), k));
        if (customer != null && !customer.isBlank()) c.put("customer", customer);
        Doc contact = engine.create("crm", CrmDocTypes.CONTACT, c, null, by);
        engine.transition("crm", CrmDocTypes.LEAD, lead.number(), "convert", Map.of("opportunity", opp.number()), by);
        engine.follow(lead, "CRM_OPPORTUNITY", opp.number(), null, by.username());
        Map<String, Object> out = Data.mapOf("opportunity", opp.number(), "contact", contact.number());
        if (customer != null && (r.customer() == null || r.customer().isBlank())) out.put("customerCreated", customer);
        return out;
    }

    /** Re-evaluates a lead's score (after activities were completed). */
    @Transactional
    public Doc rescore(String lead, Principal by) {
        Doc d = engine.get("crm", CrmDocTypes.LEAD, lead, by);
        Map<String, Object> h = new LinkedHashMap<>();
        for (var f : engine.type("crm", CrmDocTypes.LEAD).fields()) if (d.data().get(f.name()) != null) h.put(f.name(), d.data().get(f.name()));
        return engine.update("crm", CrmDocTypes.LEAD, lead, h, null, d.version(), by);
    }

    public record HandoffRequest(String opportunity, String kind, String companyCode, String plant, String storageLocation, String currency, Boolean useOpportunityPrices) {}

    /** One-click hand-off: a draft quotation (open opportunity) or sales order (won opportunity) in Sales, linked back on the opportunity. Prices come from the pricing conditions unless the opportunity's prices are asked for. */
    @Transactional
    public Map<String, Object> handoff(HandoffRequest r, Principal by) {
        Doc opp = engine.get("crm", CrmDocTypes.OPPORTUNITY, r.opportunity(), by);
        boolean order = "ORDER".equalsIgnoreCase(r.kind());
        if (order && !"WON".equals(opp.status())) throw new PlatformException.Conflict("A sales order is created from a won opportunity; this one is " + opp.status() + ".");
        if (!order && !"OPEN".equals(opp.status())) throw new PlatformException.Conflict("A quotation is created from an open opportunity; this one is " + opp.status() + ".");
        if (opp.partnerId() == null) throw new PlatformException.Invalid("Set the customer account on the opportunity first.");
        List<Map<String, Object>> src = Data.lines(opp.data());
        if (src.isEmpty()) throw new PlatformException.Invalid("The opportunity has no product lines to hand over.");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : src) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("material", l.get("material")); x.put("qty", l.get("qty")); x.put("uom", l.get("uom"));
            if (Boolean.TRUE.equals(r.useOpportunityPrices())) x.put("unitPrice", l.get("unitPrice"));
            lines.add(x);
        }
        String number = sales.createDraft(new SalesApi.DraftRequest(order ? "ORDER" : "QUOTATION", r.companyCode(), r.plant(), r.storageLocation(), opp.partnerId(),
                r.currency() == null || r.currency().isBlank() ? Data.str(opp.data(), "currency") : r.currency(), opp.number(), lines), by);
        engine.transition("crm", CrmDocTypes.OPPORTUNITY, opp.number(), order ? "to_order" : "to_quotation", Map.of("salesDocument", number), by);
        engine.follow(opp, order ? "SD_ORDER" : "SD_QUOTATION", number, r.companyCode(), by.username());
        return Data.mapOf("kind", order ? "ORDER" : "QUOTATION", "number", number);
    }

    // ---- read models ------------------------------------------------------------------------------------------------------------------------

    /** Open pipeline per stage and per expected close month, unweighted and weighted by the stage probability, plus won value; grouped by currency. */
    public Map<String, Object> forecast(Principal by) {
        Map<String, Map<String, long[]>> byStage = new TreeMap<>(), byMonth = new TreeMap<>();
        Map<String, long[]> won = new TreeMap<>();
        for (Doc o : engine.list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).limit(5000), by)) {
            String cur = Data.str(o.data(), "currency") == null ? "?" : Data.str(o.data(), "currency");
            if ("OPEN".equals(o.status())) {
                add(byStage, cur + "|" + Data.str(o.data(), "stage"), o.amount(), Data.lng(o.data(), "weightedAmount"));
                String close = Data.str(o.data(), "expectedClose");
                add(byMonth, cur + "|" + (close == null ? "no date" : close.substring(0, 7)), o.amount(), Data.lng(o.data(), "weightedAmount"));
            } else if ("WON".equals(o.status())) {
                long[] w = won.computeIfAbsent(cur, k -> new long[2]); w[0]++; w[1] += o.amount();
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("byStage", rows(byStage, "stage")); out.put("byMonth", rows(byMonth, "month"));
        List<Object> w = new ArrayList<>();
        won.forEach((c, v) -> w.add(Data.mapOf("currency", c, "count", v[0], "amount", v[1])));
        out.put("won", w);
        return out;
    }

    private static void add(Map<String, Map<String, long[]>> m, String key, long amount, long weighted) {
        long[] v = m.computeIfAbsent("x", k -> new TreeMap<String, long[]>()).computeIfAbsent(key, k -> new long[3]);
        v[0]++; v[1] += amount; v[2] += weighted;
    }

    private static List<Object> rows(Map<String, Map<String, long[]>> m, String label) {
        List<Object> out = new ArrayList<>();
        for (Map.Entry<String, long[]> e : m.getOrDefault("x", Map.of()).entrySet()) {
            String[] k = e.getKey().split("\\|", 2);
            out.add(Data.mapOf("currency", k[0], label, k[1], "count", e.getValue()[0], "amount", e.getValue()[1], "weighted", e.getValue()[2]));
        }
        return out;
    }

    public List<Map<String, Object>> slaOverview(Principal by) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String st : new String[] {"OPEN", "IN_PROGRESS"}) for (Doc t : engine.list("crm", CrmDocTypes.TICKET, RecordStore.Query.of(CrmDocTypes.TICKET).status(st).limit(1000), by)) out.add(rules.slaState(t));
        out.sort(Comparator.comparing((Map<String, Object> m) -> rank(String.valueOf(m.get("resolution"))) + rank(String.valueOf(m.get("response")))).reversed().thenComparing(m -> String.valueOf(m.get("number"))));
        return out;
    }

    private static int rank(String s) { return switch (s) { case "BREACHED" -> 3; case "AT_RISK" -> 2; case "OK" -> 1; default -> 0; }; }

    public Map<String, Object> campaignResponse(String campaign, Principal by) {
        Doc c = engine.get("crm", CrmDocTypes.CAMPAIGN, campaign, by);
        List<Doc> leads = engine.list("crm", CrmDocTypes.LEAD, RecordStore.Query.of(CrmDocTypes.LEAD).data("campaign", campaign).limit(5000), by);
        Map<String, Long> byStatus = new TreeMap<>();
        long won = 0, wonValue = 0, opps = 0;
        for (Doc l : leads) {
            byStatus.merge(l.status(), 1L, Long::sum);
            String op = Data.str(l.data(), "opportunity");
            if (op != null) {
                opps++;
                Doc o = engine.get("crm", CrmDocTypes.OPPORTUNITY, op, by);
                if ("WON".equals(o.status())) { won++; wonValue += o.amount(); }
            }
        }
        long budget = c.data().get("budget") == null ? 0 : Data.lng(c.data(), "budget");
        return Data.mapOf("campaign", c.number(), "name", Data.str(c.data(), "name"), "status", c.status(), "leads", (long) leads.size(), "leadsByStatus", new LinkedHashMap<>(byStatus), "opportunities", opps, "opportunitiesWon", won, "wonValue", wonValue,
                "budget", budget, "costPerLead", leads.isEmpty() ? 0L : budget / leads.size(),
                "conversionBp", leads.isEmpty() ? null : opps * 10_000 / leads.size(), "costPerWin", won == 0 ? null : budget / won, "roiBp", budget == 0 ? null : (wonValue - budget) * 10_000 / budget,
                "attribution", "First touch: a won opportunity counts fully for the campaign of its originating lead; no multi-touch model.");
    }

    /** Everything known about a customer account that the caller may see: contacts, opportunities, tickets, activities, sales documents and (with a company code) the receivable balance. */
    public Map<String, Object> customer360(String customer, String company, Principal by) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customer", customer);
        out.put("contacts", brief(by, CrmDocTypes.CONTACT, customer, "name", "role", "email", "phone"));
        out.put("opportunities", brief(by, CrmDocTypes.OPPORTUNITY, customer, "name", "stage", "currency"));
        out.put("tickets", brief(by, CrmDocTypes.TICKET, customer, "subject", "priority"));
        List<Object> acts = new ArrayList<>();
        if (by.has("crm.activity.read")) for (Doc a : engine.list("crm", CrmDocTypes.ACTIVITY, RecordStore.Query.of(CrmDocTypes.ACTIVITY).data("relatedNumber", customer).limit(50), by)) if ("CUSTOMER".equals(Data.str(a.data(), "relatedKind"))) acts.add(Data.mapOf("number", a.number(), "status", a.status(), "type", Data.str(a.data(), "type"), "subject", Data.str(a.data(), "subject")));
        out.put("activities", acts);
        out.put("sales", sales.customerDocuments(customer, by));
        if (company != null && !company.isBlank() && by.has("fi.open_item.read") && by.canAccess(Principal.SCOPE_COMPANY_CODE, company)) {
            out.put("receivableBalance", receivables.openBalanceLocal(company, customer));
            out.put("openInvoices", (long) receivables.open(company, customer).size());
        }
        return out;
    }

    private List<Object> brief(Principal by, String kind, String customer, String... keys) {
        List<Object> rows = new ArrayList<>();
        if (!by.has("crm." + kind.toLowerCase() + ".read")) return rows;
        for (Doc d : engine.list("crm", kind, RecordStore.Query.of(kind).partner(customer).limit(50), by)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("number", d.number()); m.put("status", d.status()); if (d.amount() != 0) m.put("amount", d.amount());
            for (String k : keys) if (Data.str(d.data(), k) != null) m.put(k, Data.str(d.data(), k));
            rows.add(m);
        }
        return rows;
    }
}
