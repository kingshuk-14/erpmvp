package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Milestone-based progress billing (PS-003). A plan holds the contract value, an advance percentage, a retention percentage and stage milestones (a share of the contract value each, or a
 * fixed amount for variation stages). The advance is invoiced once; each achieved stage is invoiced for its share minus the advance recovered pro rata and the retention withheld; the retention
 * is invoiced when released. Invoices are issued through Sales ({@link ProjectBillingApi}) and posted to the customer receivable. Tax is entered by the user, never calculated (approval A-32).
 */
@Service
public class BillingPlanService {
    private final RecordStores stores;
    /** PS-041: with ps.billplan.approval_enabled on, activation goes through the approval chain configured for billing plans. */
    public boolean approvalOnActivation(Doc d) { return config.bool(com.alphaxine.alphavyne.ps.api.PsB1.CFG_BILLPLAN_APPROVAL, d.companyCode()); }

    private final ConfigApi config;
    private final ProjectBillingApi billing;
    private final EvmService evm;
    private final Clock clock;

    private final StructureRules structure;

    public BillingPlanService(RecordStores stores, ConfigApi config, ProjectBillingApi billing, EvmService evm, Clock clock) { this(stores, config, billing, evm, clock, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public BillingPlanService(RecordStores stores, ConfigApi config, ProjectBillingApi billing, EvmService evm, Clock clock, StructureRules structure) { this.stores = stores; this.config = config; this.billing = billing; this.evm = evm; this.clock = clock; this.structure = structure; }

    private RecordStore store() { return stores.of("ps"); }

    static long bp(long amount, long bp) { return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10000), 0, RoundingMode.HALF_UP).longValueExact(); }

    private Doc project(String number) { return store().find(PsDocTypes.PROJECT, number).orElseThrow(() -> new PlatformException.Invalid("Project " + number + " does not exist.")); }

    public Doc beforeSave(Doc d, boolean creating) {
        Doc prj = project(Data.str(d.data(), "project"));
        List<String> errors = new ArrayList<>();
        if ("CLOSED".equals(prj.status()) || "CANCELLED".equals(prj.status())) errors.add("Project " + prj.number() + " is " + prj.status() + ".");
        if (Data.str(prj.data(), "customer") == null) errors.add("Project " + prj.number() + " has no customer to invoice.");
        for (Doc o : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", prj.number()).limit(1000)))
            if (creating && !"CANCELLED".equals(o.status())) errors.add("Project " + prj.number() + " already has billing plan " + o.number() + ".");
        long value = Data.lng(d.data(), "contractValue"), adv = d.data().get("advanceBp") == null ? 0 : Data.lng(d.data(), "advanceBp"), ret = d.data().get("retentionBp") == null ? 0 : Data.lng(d.data(), "retentionBp");
        if (value <= 0) errors.add("The contract value must be greater than zero.");
        if (adv < 0 || adv > 10000) errors.add("The advance must be between 0 and 10000 basis points.");
        if (ret < 0 || ret > 10000) errors.add("The retention must be between 0 and 10000 basis points.");
        if (adv + ret > 10000) errors.add("Advance recovery and retention together would exceed 100 % of a stage.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("List at least one milestone.");
        long share = 0;
        int lastPct = -1, i = 0;
        for (Map<String, Object> l : lines) {
            boolean hasPct = l.get("percentBp") != null && Data.lng(l, "percentBp") != 0, hasAmt = l.get("amount") != null && Data.lng(l, "amount") != 0;
            if (hasPct == hasAmt) errors.add("Milestone " + (i + 1) + ": give either a share in basis points or a fixed amount.");
            if (hasPct) { share += Data.lng(l, "percentBp"); lastPct = i; if (Data.lng(l, "percentBp") < 0) errors.add("Milestone " + (i + 1) + ": the share cannot be negative."); }
            if (Data.str(l, "wbs") != null) {
                boolean found = Data.lines(prj.data()).stream().anyMatch(w -> Data.str(l, "wbs").equals(Data.str(w, "wbs")) && Data.bool(w, "leaf"));
                if (!found) errors.add("Milestone " + (i + 1) + ": WBS element " + Data.str(l, "wbs") + " is not a leaf of project " + prj.number() + ".");
                else if (structure != null) for (String b : structure.billingBlockers(prj, Data.str(l, "wbs"))) errors.add("Milestone " + (i + 1) + ": " + b);
            }
            i++;
        }
        boolean fixedOnly = lastPct < 0;
        if (!fixedOnly && share != 10000) errors.add("The milestone shares must total 10000 basis points (they total " + share + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long assigned = 0;
        for (int k = 0; k < lines.size(); k++) {
            Map<String, Object> l = lines.get(k);
            long gross;
            if (l.get("percentBp") != null && Data.lng(l, "percentBp") != 0) { gross = k == lastPct ? value - assigned : bp(value, Data.lng(l, "percentBp")); assigned += gross; }
            else gross = Data.lng(l, "amount");
            l.put("gross", gross); l.putIfAbsent("kind", l.get("percentBp") != null && Data.lng(l, "percentBp") != 0 ? "STAGE" : "VARIATION");
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("customer", Data.str(prj.data(), "customer")); m.put("advanceAmount", bp(value, adv)); m.put("currency", prj.currency());
        if (creating) { m.put("advanceInvoiced", 0L); m.put("advanceRecovered", 0L); m.put("retentionHeld", 0L); m.put("retentionReleased", 0L); m.put("invoices", new ArrayList<>()); }
        return d.withData(m).withCurrency(prj.currency());
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> invoices(Map<String, Object> m) { return m.get("invoices") instanceof List<?> l ? new ArrayList<>((List<Map<String, Object>>) l) : new ArrayList<>(); }

    private Map<String, Object> line(List<Map<String, Object>> lines, long no) {
        return lines.stream().filter(l -> Data.lng(l, "lineNo") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("The plan has no milestone line " + no + "."));
    }

    private void requireGates(String project) {
        List<String> unmet = StageGateService.unmet(store(), project, "blocksBilling");
        if (!unmet.isEmpty()) throw new PlatformException.Invalid("Stage gate " + String.join(", ", unmet) + " must be passed before anything can be invoiced.");
    }

    private ProjectBillingApi.Issued issue(Doc plan, Doc prj, String kind, long net, long tax, String ref, String text, Principal by) { return issue(plan, prj, kind, net, tax, ref, text, 0L, false, null, by); }

    private ProjectBillingApi.Issued issue(Doc plan, Doc prj, String kind, long net, long tax, String ref, String text, long retention, boolean retentionReceivable, String advanceRef, Principal by) {
        return billing.issue(new ProjectBillingApi.Invoice(prj.companyCode(), LocalDate.now(clock), prj.currency(), Data.str(prj.data(), "customer"), net, tax, prj.number(), plan.number(), kind, ref, text, retention, retentionReceivable, advanceRef), by);
    }

    /** The posted advance invoice of this plan, which later balance invoices reference (A-32: the advance is taxed on receipt, the balance invoice is for the value after recovery). */
    private static String advanceInvoice(Doc plan) {
        return invoices(plan.data()).stream().filter(x -> "ADVANCE".equals(Data.str(x, "kind")) && "POSTED".equals(x.get("status"))).map(x -> Data.str(x, "number")).findFirst().orElse(null);
    }

    public Doc onTransition(Doc plan, String action, Map<String, Object> p, Principal by) {
        if ("activate".equals(action) || "cancel".equals(action)) {
            if ("cancel".equals(action) && invoices(plan.data()).stream().anyMatch(x -> "POSTED".equals(x.get("status")))) throw new PlatformException.Invalid("Invoices of this plan are posted; cancel them first.");
            return plan;
        }
        Doc prj = project(Data.str(plan.data(), "project"));
        Map<String, Object> m = new LinkedHashMap<>(plan.data());
        List<Map<String, Object>> lines = Data.lines(plan.data()), inv = invoices(plan.data());
        long tax = p.get("tax") == null ? 0 : Data.lng(p, "tax");
        switch (action) {
            case "achieve" -> {
                Map<String, Object> l = line(lines, Data.lng(p, "line"));
                if (Boolean.TRUE.equals(l.get("achieved"))) throw new PlatformException.Invalid("Milestone " + Data.lng(l, "lineNo") + " is already achieved.");
                if (Data.str(l, "wbs") != null && config.bool(PsModuleConfig.Keys.REQUIRE_WBS_COMPLETE, null)) {
                    Map<String, Object> e = evm.report(prj.number(), LocalDate.parse(Data.str(p, "on")));
                    @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) e.get("rows");
                    Map<String, Object> w = rows.stream().filter(r -> Data.str(l, "wbs").equals(r.get("wbs"))).findFirst().orElseThrow();
                    if (!(w.get("percentComplete") instanceof Number n) || n.doubleValue() < 100.0) throw new PlatformException.Invalid("WBS element " + Data.str(l, "wbs") + " is only " + w.get("percentComplete") + " % complete in the latest progress report.");
                }
                l.put("achieved", true); l.put("achievedOn", Data.str(p, "on")); l.put("evidence", Data.str(p, "evidence")); l.put("achievedBy", by.username());
            }
            case "invoice_advance" -> {
                long adv = Data.lng(plan.data(), "advanceAmount");
                if (adv <= 0) throw new PlatformException.Invalid("This plan has no advance.");
                if (Data.lng(plan.data(), "advanceInvoiced") > 0) throw new PlatformException.Invalid("The advance is already invoiced.");
                requireGates(prj.number());
                var r = issue(plan, prj, "ADVANCE", adv, tax, plan.number() + " advance", "Advance for project " + prj.number(), by);
                m.put("advanceInvoiced", adv);
                inv.add(Data.mapOf("number", r.number(), "kind", "ADVANCE", "line", 0L, "net", adv, "tax", tax, "fiNumber", r.fiNumber(), "status", "POSTED"));
            }
            case "invoice_stage" -> {
                Map<String, Object> l = line(lines, Data.lng(p, "line"));
                if (!Boolean.TRUE.equals(l.get("achieved"))) throw new PlatformException.Invalid("Milestone " + Data.lng(l, "lineNo") + " is not achieved yet.");
                if (Boolean.TRUE.equals(l.get("billed"))) throw new PlatformException.Invalid("Milestone " + Data.lng(l, "lineNo") + " is already invoiced (" + Data.str(l, "invoice") + ").");
                long advAmt = Data.lng(plan.data(), "advanceAmount");
                if (advAmt > 0 && Data.lng(plan.data(), "advanceInvoiced") == 0) throw new PlatformException.Invalid("Invoice the advance before the first stage so that it can be recovered.");
                requireGates(prj.number());
                if (structure != null && Data.str(l, "wbs") != null) { List<String> bb = structure.billingBlockers(prj, Data.str(l, "wbs")); if (!bb.isEmpty()) throw new PlatformException.Invalid(bb); }
                long gross = Data.lng(l, "gross"), retention = bp(gross, Data.lng(plan.data(), "retentionBp")), recovery = 0;
                if (advAmt > 0) {
                    boolean last = lines.stream().filter(x -> !Boolean.TRUE.equals(x.get("billed")) && "STAGE".equals(Data.str(x, "kind"))).count() == 1 && "STAGE".equals(Data.str(l, "kind"));
                    long stageBase = lines.stream().filter(x -> "STAGE".equals(Data.str(x, "kind"))).mapToLong(x -> Data.lng(x, "gross")).sum();
                    recovery = last ? advAmt - Data.lng(plan.data(), "advanceRecovered") : "STAGE".equals(Data.str(l, "kind")) ? BigDecimal.valueOf(advAmt).multiply(BigDecimal.valueOf(gross)).divide(BigDecimal.valueOf(Math.max(1, stageBase)), 0, RoundingMode.HALF_UP).longValueExact() : 0;
                }
                long net = gross - recovery - retention;
                if (net <= 0) throw new PlatformException.Invalid("After the advance recovery (" + recovery + ") and retention (" + retention + ") nothing is left to invoice for this milestone.");
                boolean retRec = config.bool(PsModuleConfig.Keys.RETENTION_RECEIVABLE, null);
                var r = issue(plan, prj, Data.str(l, "kind"), net, tax, plan.number() + " line " + Data.lng(l, "lineNo"), "Milestone " + Data.str(l, "name") + " of project " + prj.number(), retRec ? retention : 0L, retRec, recovery > 0 ? advanceInvoice(plan) : null, by);
                l.put("billed", true); l.put("invoice", r.number()); l.put("recovery", recovery); l.put("retention", retention); l.put("net", net);
                m.put("advanceRecovered", Data.lng(plan.data(), "advanceRecovered") + recovery); m.put("retentionHeld", Data.lng(plan.data(), "retentionHeld") + retention);
                inv.add(Data.mapOf("number", r.number(), "kind", Data.str(l, "kind"), "line", Data.lng(l, "lineNo"), "net", net, "tax", tax, "fiNumber", r.fiNumber(), "status", "POSTED", "gross", gross, "recovery", recovery, "retention", retention));
            }
            case "release_retention" -> {
                long outstanding = Data.lng(plan.data(), "retentionHeld") - Data.lng(plan.data(), "retentionReleased");
                if (outstanding <= 0) throw new PlatformException.Invalid("No retention is outstanding.");
                if (config.bool(PsModuleConfig.Keys.RETENTION_AFTER_COMPLETION, null) && lines.stream().anyMatch(x -> !Boolean.TRUE.equals(x.get("billed"))))
                    throw new PlatformException.Invalid("Retention is released after every milestone is invoiced (config " + PsModuleConfig.Keys.RETENTION_AFTER_COMPLETION + ").");
                long amt = p.get("amount") == null ? outstanding : Data.lng(p, "amount");
                if (amt <= 0 || amt > outstanding) throw new PlatformException.Invalid("The release must be between 1 and the outstanding retention " + outstanding + ".");
                requireGates(prj.number());
                boolean retRec = config.bool(PsModuleConfig.Keys.RETENTION_RECEIVABLE, null);
                String due = Data.str(plan.data(), "retentionReleaseDate");
                if (retRec && due != null && LocalDate.now(clock).isBefore(LocalDate.parse(due))) throw new PlatformException.Invalid("The retention falls due on " + due + " (retention release date of the plan); it cannot be invoiced before then.");
                var r = issue(plan, prj, "RETENTION", amt, tax, plan.number() + " retention", "Retention release for project " + prj.number(), 0L, retRec, null, by);
                m.put("retentionReleased", Data.lng(plan.data(), "retentionReleased") + amt);
                inv.add(Data.mapOf("number", r.number(), "kind", "RETENTION", "line", 0L, "net", amt, "tax", tax, "fiNumber", r.fiNumber(), "status", "POSTED"));
            }
            case "cancel_invoice" -> {
                Map<String, Object> x = inv.stream().filter(i -> Data.str(p, "invoice").equals(i.get("number"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("Invoice " + Data.str(p, "invoice") + " does not belong to this plan."));
                if (!"POSTED".equals(x.get("status"))) throw new PlatformException.Invalid("Invoice " + x.get("number") + " is already cancelled.");
                String kind = String.valueOf(x.get("kind"));
                if ("ADVANCE".equals(kind) && lines.stream().anyMatch(l -> Boolean.TRUE.equals(l.get("billed")))) throw new PlatformException.Invalid("Stages recovered this advance; cancel their invoices first.");
                if (!"RETENTION".equals(kind) && !"ADVANCE".equals(kind) && Data.lng(plan.data(), "retentionReleased") > 0) throw new PlatformException.Invalid("Retention was released; cancel that invoice first.");
                billing.cancel(Data.str(p, "invoice"), Data.str(p, "reason"), by);
                x.put("status", "CANCELLED");
                if ("ADVANCE".equals(kind)) m.put("advanceInvoiced", 0L);
                else if ("RETENTION".equals(kind)) m.put("retentionReleased", Data.lng(plan.data(), "retentionReleased") - Data.lng(x, "net"));
                else {
                    Map<String, Object> l = line(lines, Data.lng(x, "line"));
                    l.put("billed", false); l.remove("invoice");
                    m.put("advanceRecovered", Data.lng(plan.data(), "advanceRecovered") - Data.lng(x, "recovery")); m.put("retentionHeld", Data.lng(plan.data(), "retentionHeld") - Data.lng(x, "retention"));
                }
            }
            default -> { return plan; }
        }
        m.put("lines", lines); m.put("invoices", inv);
        return plan.withData(m);
    }
}
