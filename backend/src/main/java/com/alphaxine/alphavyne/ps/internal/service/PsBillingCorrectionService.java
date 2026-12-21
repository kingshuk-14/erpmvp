package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * PS-030: credit notes, advance refunds and billing corrections on a project billing plan. Nothing is posted here: a credit is a memo request in Sales (BILLREQ, reference type PROJBILL), which Sales
 * approves and releases (maker-checker) and which posts the credit with the amounts the user entered (no tax is calculated). The plan changes only when {@code confirm_credit} finds the memo RELEASED, so a
 * credit that is still waiting never frees a milestone for a second invoice. Off by default ({@code ps.billing.corrections_enabled}).
 */
@Service
public class PsBillingCorrectionService {
    private static final String SD = "sd", BILLREQ = "BILLREQ";
    private final ConfigApi config;
    private final DocEngine engine;
    private final Clock clock;

    public PsBillingCorrectionService(ConfigApi config, @Lazy DocEngine engine, Clock clock) { this.config = config; this.engine = engine; this.clock = clock; }

    public static boolean handles(String action) { return "credit_invoice".equals(action) || "refund_advance".equals(action) || "confirm_credit".equals(action); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> data, String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (data.get(key) instanceof List<?> l) for (Object o : l) out.add(new LinkedHashMap<>((Map<String, Object>) o));
        return out;
    }

    public Doc onTransition(Doc plan, String action, Map<String, Object> p, Principal by) {
        if (!config.bool(PsW3.CFG_BILL_CORRECTIONS, plan.companyCode())) throw new PlatformException.Conflict("Billing corrections are switched off (" + PsW3.CFG_BILL_CORRECTIONS + ").");
        Map<String, Object> m = new LinkedHashMap<>(plan.data());
        List<Map<String, Object>> inv = list(plan.data(), "invoices"), credits = list(plan.data(), "credits");
        switch (action) {
            case "credit_invoice" -> {
                Map<String, Object> x = inv.stream().filter(i -> Data.str(p, "invoice").equals(i.get("number"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("Invoice " + Data.str(p, "invoice") + " does not belong to this plan."));
                if (!"POSTED".equals(x.get("status"))) throw new PlatformException.Invalid("Invoice " + x.get("number") + " is " + x.get("status") + "; only a posted invoice is credited.");
                long net = Data.lng(x, "net"), open = net - pending(credits, Data.str(x, "number"), false);
                long amt = p.get("amount") == null ? open : Data.lng(p, "amount");
                if (amt <= 0 || amt > open) throw new PlatformException.Invalid("The credit must be between 1 and " + open + " (invoice net less credits already requested or applied).");
                boolean reopen = "YES".equalsIgnoreCase(Data.str(p, "reopen"));
                if (reopen && !"STAGE".equals(String.valueOf(x.get("kind"))) && !"VARIATION".equals(String.valueOf(x.get("kind")))) throw new PlatformException.Invalid("Only a milestone invoice can be billed again.");
                if (reopen && amt != net) throw new PlatformException.Invalid("To bill the milestone again, credit the whole invoice (" + net + ").");
                String memo = request(plan, Data.str(x, "number"), amt, p.get("tax") == null ? 0 : Data.lng(p, "tax"), Data.str(p, "reason"), "Credit of " + x.get("kind") + " invoice " + x.get("number"), by);
                credits.add(Data.mapOf("memo", memo, "invoice", Data.str(x, "number"), "kind", String.valueOf(x.get("kind")), "net", amt, "reopen", reopen, "status", "REQUESTED", "requestedBy", by.username(), "reason", Data.str(p, "reason")));
            }
            case "refund_advance" -> {
                Map<String, Object> adv = inv.stream().filter(i -> "ADVANCE".equals(i.get("kind")) && "POSTED".equals(i.get("status"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("This plan has no posted advance invoice."));
                long open = Data.lng(plan.data(), "advanceInvoiced") - Data.lng(plan.data(), "advanceRecovered") - pending(credits, Data.str(adv, "number"), false);
                long amt = p.get("amount") == null ? open : Data.lng(p, "amount");
                if (amt <= 0 || amt > open) throw new PlatformException.Invalid("The refund must be between 1 and the advance not yet recovered (" + open + ").");
                String memo = request(plan, Data.str(adv, "number"), amt, p.get("tax") == null ? 0 : Data.lng(p, "tax"), Data.str(p, "reason"), "Refund of the unrecovered advance " + adv.get("number"), by);
                credits.add(Data.mapOf("memo", memo, "invoice", Data.str(adv, "number"), "kind", "ADVANCE", "net", amt, "reopen", false, "status", "REQUESTED", "requestedBy", by.username(), "reason", Data.str(p, "reason")));
            }
            default -> {   // confirm_credit
                Map<String, Object> c = credits.stream().filter(i -> Data.str(p, "memo").equals(i.get("memo"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("Memo " + Data.str(p, "memo") + " is not a credit of this plan."));
                if (!"REQUESTED".equals(c.get("status"))) throw new PlatformException.Invalid("Memo " + c.get("memo") + " is already " + c.get("status") + ".");
                Doc memo = engine.get(SD, BILLREQ, Data.str(c, "memo"), by);
                if ("REJECTED".equals(memo.status()) || "CANCELLED".equals(memo.status())) { c.put("status", memo.status()); break; }
                if (!"RELEASED".equals(memo.status())) throw new PlatformException.Invalid("Memo " + memo.number() + " is " + memo.status() + "; Sales has to release it first.");
                apply(plan, m, inv, c);
                c.put("status", "APPLIED"); c.put("appliedOn", LocalDate.now(clock).toString());
            }
        }
        m.put("invoices", inv); m.put("credits", credits);
        if (m.get("lines") == null) m.put("lines", plan.data().get("lines"));
        return plan.withData(m);
    }

    private static long pending(List<Map<String, Object>> credits, String invoice, boolean unused) {
        long s = 0;
        for (Map<String, Object> c : credits) if (invoice.equals(c.get("invoice")) && ("REQUESTED".equals(c.get("status")) || "APPLIED".equals(c.get("status")))) s += Data.lng(c, "net");
        return s;
    }

    /** What a released credit does to the plan's counters. */
    @SuppressWarnings("unchecked")
    private void apply(Doc plan, Map<String, Object> m, List<Map<String, Object>> inv, Map<String, Object> c) {
        long amt = Data.lng(c, "net");
        Map<String, Object> x = inv.stream().filter(i -> Data.str(c, "invoice").equals(i.get("number"))).findFirst().orElseThrow();
        String kind = Data.str(c, "kind");
        long creditedTotal = Data.lng(x, "credited") + amt;
        x.put("credited", creditedTotal);
        if ("ADVANCE".equals(kind)) m.put("advanceRefunded", Data.lng(plan.data(), "advanceRefunded") + amt);
        else if ("RETENTION".equals(kind)) m.put("retentionReleased", Data.lng(plan.data(), "retentionReleased") - amt);
        else if (Boolean.TRUE.equals(c.get("reopen"))) {
            List<Map<String, Object>> lines = list(plan.data(), "lines");
            Map<String, Object> l = lines.stream().filter(y -> Data.lng(y, "lineNo") == Data.lng(x, "line")).findFirst().orElseThrow();
            l.put("billed", false); l.remove("invoice");
            m.put("advanceRecovered", Data.lng(plan.data(), "advanceRecovered") - Data.lng(x, "recovery")); m.put("retentionHeld", Data.lng(plan.data(), "retentionHeld") - Data.lng(x, "retention"));
            x.put("status", "CREDITED");
            m.put("lines", lines);
        }
    }

    private String request(Doc plan, String invoice, long amount, long tax, String reason, String text, Principal by) {
        Doc prj = engine.get("ps", PsDocTypes.PROJECT, Data.str(plan.data(), "project"), by);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", prj.companyCode()); h.put("customer", Data.str(prj.data(), "customer")); h.put("requestType", "CREDIT"); h.put("docDate", LocalDate.now(clock).toString()); h.put("currency", prj.currency());
        h.put("refType", "PROJBILL"); h.put("refNumber", invoice); h.put("reason", reason); h.put("project", prj.number()); h.put("note", "From billing plan " + plan.number());
        Doc d = engine.create(SD, BILLREQ, h, List.of(Data.mapOf("description", text, "amount", amount, "taxAmount", tax)), by);
        return d.number();
    }
}
