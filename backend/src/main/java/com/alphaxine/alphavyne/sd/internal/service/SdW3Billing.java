package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.EventPosting;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW3b;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

/**
 * Wave W3 Sales billing parts: the proposal of combined invoices (SD-055: groups the deliveries that are due by the split criteria; creates no invoice, A-1760 stays open) and the down payment request (SD-059: invoices the request through
 * {@link EventPosting}, which refuses when Finance has no template or account determination for the event). Clearing the down payment in the final invoice is NOT built.
 */
@Service
public class SdW3Billing {
    private final RecordStores stores;
    private final ConfigApi config;
    private final DueList due;
    private final List<EventPosting> events;
    private final Clock clock;

    @Autowired
    public SdW3Billing(RecordStores stores, ConfigApi config, @org.springframework.context.annotation.Lazy DueList due, List<EventPosting> events, Clock clock) { this.stores = stores; this.config = config; this.due = due; this.events = events; this.clock = clock; }

    private RecordStore sd() { return stores.of("sd"); }

    private void requireOn(String key, String what) { if (!config.bool(key, null)) throw new PlatformException.Conflict(what + " is switched off (configuration " + key + ")."); }

    // ---- SD-055 combined invoice proposal --------------------------------------------------------------------------------------------------------

    /**
     * Groups the deliveries that are due (status DUE of the due list) by customer and currency plus the criteria in sd.billing.split_criteria: ORDER, PAYMENT_TERMS, MONTH. A proposal only; billing still creates one invoice per delivery
     * (the billing model is the open decision A-1760).
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> billingGroups(String company, LocalDate asOf, String customer) {
        requireOn(SdW3b.CFG_COMBINE, "Combined invoice proposals");
        String crit = config.string(SdW3b.CFG_SPLIT_CRITERIA, company);
        List<String> criteria = new ArrayList<>();
        if (crit != null) for (String c : crit.split(",")) if (!c.isBlank()) criteria.add(c.trim().toUpperCase(java.util.Locale.ROOT));
        for (String c : criteria) if (!List.of("ORDER", "PAYMENT_TERMS", "MONTH").contains(c)) throw new PlatformException.Invalid("Split criterion " + c + " is not known; use ORDER, PAYMENT_TERMS or MONTH.");
        Map<String, Map<String, Object>> groups = new LinkedHashMap<>();
        for (Object o : (List<Object>) due.dueList(company, asOf, customer).get("rows")) {
            Map<String, Object> r = (Map<String, Object>) o;
            if (!"DUE".equals(r.get("status"))) continue;
            Doc so = r.get("order") == null ? null : sd().find(SdDocTypes.ORDER, String.valueOf(r.get("order"))).orElse(null);
            StringBuilder key = new StringBuilder(r.get("customer") + "|" + r.get("currency"));
            Map<String, Object> split = new LinkedHashMap<>();
            for (String c : criteria) {
                String v = switch (c) {
                    case "ORDER" -> String.valueOf(r.get("order"));
                    case "PAYMENT_TERMS" -> String.valueOf(so == null ? null : Data.str(so.data(), "paymentTerms"));
                    default -> String.valueOf(r.get("goodsIssueDate")).substring(0, 7);
                };
                key.append('|').append(v);
                split.put(c, v);
            }
            Map<String, Object> g = groups.computeIfAbsent(key.toString(), k -> new LinkedHashMap<>(Data.mapOf("customer", r.get("customer"), "currency", r.get("currency"), "split", split, "deliveries", new ArrayList<String>(), "openValue", 0L)));
            ((List<String>) g.get("deliveries")).add((String) r.get("delivery"));
            g.put("openValue", Data.lng(g, "openValue") + Data.lng(r, "openValue"));
        }
        return Data.mapOf("company", company, "criteria", criteria, "groups", new ArrayList<>(groups.values()), "note", "A proposal only: billing still makes one invoice per delivery. Combining them into one invoice needs the billing-model decision A-1760.");
    }

    // ---- SD-059 down payment request -------------------------------------------------------------------------------------------------------------

    private EventPosting poster() {
        if (events.isEmpty()) throw new PlatformException.Conflict("Finance posting events are not available; nothing is posted.");
        return events.get(0);
    }

    private String event(Doc d) {
        String e = Data.str(d.data(), "businessEvent");
        return e == null || e.isBlank() ? config.string(SdW3b.CFG_DOWN_PAYMENT_EVENT, d.companyCode()) : e;
    }

    public Doc downPaymentSave(Doc d) {
        requireOn(SdW3b.CFG_DOWN_PAYMENT, "Down payment requests");
        Doc order = sd().find(SdDocTypes.ORDER, Data.str(d.data(), "order")).orElseThrow(() -> new PlatformException.Invalid("Sales order " + Data.str(d.data(), "order") + " does not exist."));
        List<String> errors = new ArrayList<>();
        if (!order.companyCode().equals(d.companyCode())) errors.add("The company code must be the order's (" + order.companyCode() + ").");
        if (!java.util.Objects.equals(order.partnerId(), Data.str(d.data(), "customer"))) errors.add("The customer must be the order's (" + order.partnerId() + ").");
        if (order.currency() != null && !order.currency().equals(d.currency())) errors.add("The currency must be the order's (" + order.currency() + ").");
        if (List.of("CANCELLED", "REJECTED").contains(order.status())) errors.add("Order " + order.number() + " is " + order.status() + ".");
        long amt = d.amount();
        if (amt <= 0) errors.add("The down payment must be above zero.");
        long cap = config.number(SdW3b.CFG_DOWN_PAYMENT_MAX_BP, d.companyCode());
        if (cap <= 0) cap = 10_000;
        long others = 0;
        for (Doc o : sd().list(RecordStore.Query.of(SdW3b.DOWN_PAYMENT).data("order", order.number()).limit(10_000)))
            if (!o.number().equals(d.number()) && ("DRAFT".equals(o.status()) || "INVOICED".equals(o.status()))) others += o.amount();
        long allowed = java.math.BigDecimal.valueOf(order.amount()).multiply(java.math.BigDecimal.valueOf(cap)).divide(java.math.BigDecimal.valueOf(10_000), 0, java.math.RoundingMode.DOWN).longValue();
        if (others + amt > allowed) errors.add("Down payments of " + (others + amt) + " would be above " + allowed + " (" + cap + " basis points of the order value " + order.amount() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private PostingRequest request(Doc d, boolean probe, String actor) {
        long amt = d.amount();
        return new PostingRequest(event(d), d.companyCode(), LocalDate.parse(Data.str(d.data(), "docDate")), d.currency(), "sd", "SD_DOWN_PAYMENT", d.number(), d.partnerId(), "Down payment request " + d.number(), Data.str(d.data(), "order"),
                Map.of(), List.of(new PostingRequest.Item("AMOUNT", probe ? Math.max(1, amt) : amt, Map.of(), Data.str(d.data(), "order"))), List.of(), actor);
    }

    public Doc downPaymentInvoice(Doc d, Principal by) {
        requireOn(SdW3b.CFG_DOWN_PAYMENT, "Down payment requests");
        String ev = event(d);
        if (ev == null || ev.isBlank()) throw new PlatformException.Conflict("No Finance business event is configured for down payments (" + SdW3b.CFG_DOWN_PAYMENT_EVENT + "); nothing is posted.");
        List<String> problems = poster().problems(request(d, true, by.username()));
        if (!problems.isEmpty()) throw new PlatformException.Conflict("Event " + ev + " cannot be posted for company code " + d.companyCode() + ": " + String.join("; ", problems));
        PostingResult r = poster().post(request(d, false, by.username()));
        return d.put("financeDocument", r.documentNumber());
    }

    public Doc downPaymentReverse(Doc d, Map<String, Object> p, Principal by) {
        if (Data.str(d.data(), "financeDocument") != null) poster().reverse(new ReversalRequest(d.companyCode(), Data.str(d.data(), "financeDocument"), LocalDate.now(clock), String.valueOf(p.get("reason")), "sd", by.username()));
        return d;
    }

    @Component
    public static class DownPaymentHook implements DocHook {
        private final SdW3Billing w3;
        public DownPaymentHook(SdW3Billing w3) { this.w3 = w3; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW3b.DOWN_PAYMENT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.downPaymentSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "invoice".equals(action) ? w3.downPaymentInvoice(d, by) : "reverse".equals(action) ? w3.downPaymentReverse(d, p, by) : d; }
    }
}
