package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.config.CrmA1Config;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.ContractRenewalApi;
import com.alphaxine.alphavyne.sd.api.SalesApi;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Wave A1 CRM flows that call the document engine (SLA sweep with escalation, quote hand-off, renewal run, mass update, export). Kept apart from {@link CrmA1Service}, which the document hooks use. */
@Service
public class CrmA1Flows {
    private final CrmA1Service a1;
    private final DocEngine engine;
    private final CrmRules rules;
    private final ContractRenewalApi renewals;
    private final SalesApi sales;
    private final ConfigApi config;
    private final Clock clock;
    private final EventPublisher events;
    private final AuditLog audit;

    public CrmA1Flows(CrmA1Service a1, DocEngine engine, CrmRules rules, ContractRenewalApi renewals, SalesApi sales, ConfigApi config, Clock clock, EventPublisher events, AuditLog audit) {
        this.a1 = a1; this.engine = engine; this.rules = rules; this.renewals = renewals; this.sales = sales; this.config = config; this.clock = clock; this.events = events; this.audit = audit;
    }

    private RecordStore store() { return a1.store(); }

    /** Publishes at-risk and breach events once per ticket and, if configured, escalates breached tickets. Tickets waiting for the customer are skipped (the clock is stopped). */
    @Transactional
    public Map<String, Object> slaSweep(Principal by) {
        int atRisk = 0, breached = 0, escalated = 0;
        for (String st : new String[] {"OPEN", "IN_PROGRESS"}) {
            for (Doc t : store().list(RecordStore.Query.of(CrmDocTypes.TICKET).status(st).limit(2000))) {
                String res = String.valueOf(rules.slaState(t).get("resolution")), rsp = String.valueOf(rules.slaState(t).get("response"));
                boolean breach = "BREACHED".equals(res) || "BREACHED".equals(rsp), risk = "AT_RISK".equals(res) || "AT_RISK".equals(rsp);
                Doc cur = t;
                if (breach && !Data.bool(t.data(), "breachNotified")) {
                    events.publish("crm.ticket.sla_breached", t.companyCode(), Data.mapOf("number", t.number(), "priority", String.valueOf(Data.str(t.data(), "priority")), "queue", String.valueOf(Data.str(t.data(), "queue"))));
                    cur = cur.put("breachNotified", true); breached++;
                } else if (risk && !breach && !Data.bool(t.data(), "riskNotified")) {
                    events.publish("crm.ticket.sla_at_risk", t.companyCode(), Data.mapOf("number", t.number(), "priority", String.valueOf(Data.str(t.data(), "priority")), "queue", String.valueOf(Data.str(t.data(), "queue"))));
                    cur = cur.put("riskNotified", true); atRisk++;
                }
                if (cur != t) store().update(cur);
                if (breach && config.bool(CrmA1Config.ESCALATE_BREACH, null) && Data.lng(t.data(), "escalationLevel") == 0 && Data.str(t.data(), "queue") != null) {
                    engine.transition("crm", CrmDocTypes.TICKET, t.number(), "escalate", Map.of("reason", "SLA breached"), by); escalated++;
                }
            }
        }
        return Data.mapOf("atRiskNotified", atRisk, "breachNotified", breached, "escalated", escalated);
    }

    /** Creates a draft sales quotation from an accepted quote's lines and prices. Lines need a material. */
    @Transactional
    public Map<String, Object> quoteHandoff(String number, String companyCode, String plant, Principal by) {
        Doc q = engine.get("crm", CrmA1Types.QUOTE, number, by);
        if (!"ACCEPTED".equals(q.status())) throw new PlatformException.Conflict("Only an accepted quote is handed to Sales; " + number + " is " + q.status() + ".");
        if (Data.str(q.data(), "salesDocument") != null) throw new PlatformException.Conflict("Quote " + number + " was already handed over as " + Data.str(q.data(), "salesDocument") + ".");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(q.data())) {
            if (Data.str(l, "material") == null) throw new PlatformException.Invalid("Every quote line needs a material before it can go to Sales.");
            long bp = Data.lng(q.data(), "discountBp");
            lines.add(new LinkedHashMap<>(Data.mapOf("material", l.get("material"), "qty", l.get("qty"), "uom", l.get("uom"), "unitPrice", Math.round(Data.lng(l, "unitPrice") * (10000 - bp) / 10000.0))));
        }
        String doc = sales.createDraft(new SalesApi.DraftRequest("QUOTATION", companyCode, plant, null, q.partnerId(), q.currency(), Data.str(q.data(), "opportunity"), lines), by);
        store().update(store().find(CrmA1Types.QUOTE, number).orElseThrow().put("salesDocument", doc));
        audit.record(AuditEvent.of(by.username(), "crm", "handoff", CrmA1Types.QUOTE, number).withDetail("sales quotation " + doc));
        return Data.mapOf("quote", number, "salesDocument", doc);
    }

    // ---- renewals (CRM-049) -----------------------------------------------------------------------------------------------------------------

    /** Opportunities for contracts and subscriptions that end within the window and have no renewal opportunity yet. {@code dryRun} only lists them. */
    @Transactional
    public Map<String, Object> renewalRun(boolean dryRun, String stage, Principal by) {
        String from = LocalDate.now(clock).toString(), to = LocalDate.now(clock).plusDays(config.number(CrmA1Config.RENEWAL_DAYS, null)).toString();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ContractRenewalApi.Expiring e : renewals.endingBetween(from, to, by)) {
            boolean exists = !store().list(RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).data("renewalOf", e.number()).limit(1)).isEmpty();
            Map<String, Object> row = Data.mapOf("source", e.number(), "kind", e.kind(), "customer", e.customer(), "endsOn", e.endsOn(), "value", e.value(), "alreadyHasOpportunity", exists);
            if (!exists && !dryRun) {
                if (stage == null) throw new PlatformException.Invalid("Name the pipeline stage the renewal opportunities start in.");
                Map<String, Object> h = new LinkedHashMap<>(Data.mapOf("name", "Renewal of " + e.number(), "customer", e.customer(), "stage", stage, "currency", e.currency(), "estimatedValue", e.value(), "expectedClose", e.endsOn(), "renewalOf", e.number(), "owner", teamOwner(e.customer(), by)));
                row.put("opportunity", engine.create("crm", CrmDocTypes.OPPORTUNITY, h, List.of(), by).number());
                events.publish("crm.renewal.opportunity_created", null, Data.mapOf("source", e.number(), "customer", String.valueOf(e.customer())));
            }
            out.add(row);
        }
        if (!dryRun) audit.record(AuditEvent.of(by.username(), "crm", "renewal_run", "RENEWAL", from).withDetail(out.size() + " expiring, window to " + to));
        return Data.mapOf("from", from, "to", to, "dryRun", dryRun, "items", out);
    }

    private String teamOwner(String customer, Principal by) {
        return store().list(RecordStore.Query.of(CrmA1Types.ACCOUNT_TEAM).status("ACTIVE").partner(customer).limit(50)).stream().filter(t -> "OWNER".equals(Data.str(t.data(), "role"))).map(t -> Data.str(t.data(), "user")).findFirst().orElse(by.username());
    }

    // ---- mass update and export (CRM-044) ----------------------------------------------------------------------------------------------------

    /** Changes one allowed field on many documents, each through the engine (so rules, scope and audit apply); returns what changed and what was refused. */
    public Map<String, Object> massUpdate(String kind, List<String> numbers, String field, String value, Principal by) {
        if (!List.of(CrmDocTypes.LEAD, CrmDocTypes.OPPORTUNITY, CrmDocTypes.TICKET).contains(kind)) throw new PlatformException.Invalid("Mass update is offered for leads, opportunities and tickets.");
        if (!"owner".equals(field) && !"source".equals(field)) throw new PlatformException.Invalid("Only the owner or source can be changed in bulk.");
        if (numbers == null || numbers.isEmpty() || numbers.size() > 500) throw new PlatformException.Invalid("Choose between 1 and 500 records.");
        if (value == null || value.isBlank()) throw new PlatformException.Invalid("Give the new value.");
        List<String> done = new ArrayList<>(); Map<String, String> refused = new LinkedHashMap<>();
        for (String n : numbers) {
            try {
                Doc d = engine.get("crm", kind, n, by);
                Map<String, Object> h = new LinkedHashMap<>(d.data()); h.put(field, value);
                if ("owner".equals(field) && !CrmDocTypes.TICKET.equals(kind)) engine.transition("crm", kind, n, "reassign", Map.of("owner", value, "reason", "mass update"), by);
                else engine.update("crm", kind, n, h, null, d.version(), by);
                done.add(n);
            } catch (PlatformException e) { refused.put(n, e.getMessage()); }
        }
        audit.record(AuditEvent.of(by.username(), "crm", "mass_update", kind, field).withDetail(done.size() + " changed to " + value + ", " + refused.size() + " refused"));
        return Data.mapOf("changed", done, "refused", refused);
    }

    /** CSV of one kind, limited to what the caller may read, for the chosen columns. */
    public String exportCsv(String kind, List<String> columns, Principal by) {
        if (!List.of(CrmDocTypes.LEAD, CrmDocTypes.CONTACT, CrmDocTypes.OPPORTUNITY, CrmDocTypes.TICKET).contains(kind)) throw new PlatformException.Invalid("Export is offered for leads, contacts, opportunities and tickets.");
        StringBuilder b = new StringBuilder("number,status," + String.join(",", columns) + "\n");
        for (Doc d : engine.list("crm", kind, RecordStore.Query.of(kind).limit(5000), by)) {
            b.append(csv(d.number())).append(',').append(csv(d.status()));
            for (String c : columns) b.append(',').append(csv(Data.str(d.data(), c)));
            b.append('\n');
        }
        audit.record(AuditEvent.of(by.username(), "crm", "export", kind, "csv").withDetail("columns " + columns));
        return b.toString();
    }

    private static String csv(String s) {
        if (s == null) return "";
        String x = s.replace("\"", "\"\"");
        if (!x.isEmpty() && "=+-@".indexOf(x.charAt(0)) >= 0) x = "'" + x;   // spreadsheet formula injection
        return x.contains(",") || x.contains("\"") || x.contains("\n") || x.startsWith("'") ? "\"" + x + "\"" : x;
    }
}
