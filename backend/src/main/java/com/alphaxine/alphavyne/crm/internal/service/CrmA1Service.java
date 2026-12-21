package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.config.CrmA1Config;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wave A1 behaviour of CRM: owners and account teams (CRM-002, 003), account lifecycle (CRM-014), entitlements (CRM-034), business-hours SLA with pause (CRM-032), ticket queues and escalation (CRM-033),
 * quotes (CRM-020), renewals (CRM-049), mass update and export (CRM-044). Everything is driven by documents and reference data the administrator maintains; nothing statutory is built in.
 */
@Service
public class CrmA1Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;
    private final EventPublisher events;
    private final AuditLog audit;

    public CrmA1Service(RecordStores stores, ConfigApi config, Clock clock, EventPublisher events, AuditLog audit) {
        this.stores = stores; this.config = config; this.clock = clock; this.events = events; this.audit = audit;
    }

    RecordStore store() { return stores.of("crm"); }

    // ---- owners and teams (CRM-002, 003) ----------------------------------------------------------------------------------------------------

    /** Owner defaulting on create; with {@code crm.owner.restrict_to_owner} on, an edit by someone who is neither owner nor team member nor allowed to reassign is refused. */
    public Doc ownerOnSave(Doc d, Principal by, boolean creating) {
        String owner = Data.str(d.data(), "owner");
        if (creating) return owner == null && config.bool(CrmA1Config.OWNER_DEFAULT, null) ? d.put("owner", by.username()) : d;
        if (config.bool(CrmA1Config.OWNER_ENFORCE, null) && owner != null && !owner.equals(by.username()) && !by.has(CrmA1Types.P_REASSIGN) && !isTeamMember(d.partnerId(), by.username()))
            throw new PlatformException.Forbidden("Only the owner (" + owner + "), a member of the customer's account team or someone allowed to reassign may change " + d.number() + ".");
        return d;
    }

    boolean isTeamMember(String customer, String user) {
        if (customer == null) return false;
        return !store().list(RecordStore.Query.of(CrmA1Types.ACCOUNT_TEAM).status("ACTIVE").partner(customer).data("user", user).limit(1)).isEmpty();
    }

    public Doc reassign(Doc d, Map<String, Object> params, Principal by) {
        String to = Data.str(params, "owner");
        if (to == null) throw new PlatformException.Invalid("Name the new owner.");
        List<Object> hist = d.data().get("ownerHistory") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        hist.add(Data.mapOf("from", String.valueOf(Data.str(d.data(), "owner")), "to", to, "by", by.username(), "at", Instant.now(clock).toString(), "reason", String.valueOf(Data.str(params, "reason"))));
        audit.record(AuditEvent.of(by.username(), "crm", "reassign", d.kind(), d.number()).withBefore(Data.mapOf("owner", Data.str(d.data(), "owner"))).withAfter(Data.mapOf("owner", to)));
        return d.put("owner", to).put("ownerHistory", hist);
    }

    public Doc teamBeforeSave(Doc d, boolean creating) {
        if (!creating) return d;
        String user = Data.str(d.data(), "user"), role = Data.str(d.data(), "role"), cust = Data.str(d.data(), "customer");
        for (Doc x : store().list(RecordStore.Query.of(CrmA1Types.ACCOUNT_TEAM).status("ACTIVE").partner(cust).limit(500))) {
            if (user.equals(Data.str(x.data(), "user")) && role.equals(Data.str(x.data(), "role"))) throw new PlatformException.Conflict(user + " is already " + role + " on this account (" + x.number() + ").");
            if ("OWNER".equals(role) && "OWNER".equals(Data.str(x.data(), "role"))) throw new PlatformException.Conflict("The account already has an owner (" + x.number() + "); end that membership first.");
        }
        return d;
    }

    // ---- accounts (CRM-014) -----------------------------------------------------------------------------------------------------------------

    public Doc accountBeforeSave(Doc d, Principal by, boolean creating) {
        if (creating) {
            String cust = Data.str(d.data(), "customer");
            if (!store().list(RecordStore.Query.of(CrmA1Types.ACCOUNT).partner(cust).limit(1)).isEmpty()) throw new PlatformException.Conflict("Customer " + cust + " already has an account record.");
        }
        return ownerOnSave(d, by, creating);
    }

    public Doc accountTransition(Doc d, String action) {
        return "become_customer".equals(action) ? d.put("firstOrderOn", LocalDate.now(clock).toString()) : d;
    }

    // ---- entitlements (CRM-034) -------------------------------------------------------------------------------------------------------------

    public Doc entitlementBeforeSave(Doc d) {
        String from = Data.str(d.data(), "validFrom"), to = Data.str(d.data(), "validTo");
        if (LocalDate.parse(to).isBefore(LocalDate.parse(from))) throw new PlatformException.Invalid("Covered until is before covered from.");
        if (d.data().get("hoursBucketMinutes") != null && Data.lng(d.data(), "hoursBucketMinutes") < 0) throw new PlatformException.Invalid("The hours bucket must not be negative.");
        return d.data().get("minutesUsed") == null ? d.put("minutesUsed", 0L) : d;
    }

    Optional<Doc> activeEntitlement(String customer) {
        String today = LocalDate.now(clock).toString();
        return store().list(RecordStore.Query.of(CrmA1Types.ENTITLEMENT).status("ACTIVE").partner(customer).limit(200)).stream()
                .filter(e -> Data.str(e.data(), "validFrom").compareTo(today) <= 0 && Data.str(e.data(), "validTo").compareTo(today) >= 0).min(Comparator.comparing(Doc::number));
    }

    // ---- tickets (CRM-032, 033, 034) ---------------------------------------------------------------------------------------------------------

    /** Before the SLA clock starts on a new ticket: ownership, entitlement and the SLA policy the entitlement gives. */
    public Doc ticketPre(Doc d, Principal by, boolean creating) {
        if (!creating) return d;
        d = ownerOnSave(d, by, true);
        Optional<Doc> ent = d.partnerId() == null ? Optional.empty() : activeEntitlement(d.partnerId());
        if (config.bool(CrmA1Config.ENT_REQUIRED, null) && ent.isEmpty()) throw new PlatformException.Invalid("Customer " + d.partnerId() + " has no active entitlement covering today; add one before raising a ticket.");
        if (ent.isPresent()) {
            d = d.put("entitlement", ent.get().number());
            String pol = Data.str(ent.get().data(), "slaPolicy");
            if (pol != null && Data.str(d.data(), "slaPolicy") == null) d = d.put("slaPolicy", pol);
        }
        return d;
    }

    /** After the standard SLA deadlines: business-hours deadlines and queue routing. */
    public Doc ticketPost(Doc d, boolean creating) {
        if (!creating) return d;
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (config.bool(CrmA1Config.SLA_BUSINESS, null) && Data.str(m, "slaPolicy") != null) {
            Doc pol = store().find("ref." + CrmDocTypes.SLA_POLICY, Data.str(m, "slaPolicy")).orElse(null);
            BusinessTime bt = pol == null ? null : calendar(Data.str(pol.data(), "calendar"));
            if (bt != null) {
                Instant now = Instant.parse(Data.str(m, "openedAt"));
                m.put("respondBy", bt.add(now, Data.lng(pol.data(), "responseHours") * 60).toString());
                m.put("resolveBy", bt.add(now, Data.lng(pol.data(), "resolveHours") * 60).toString());
                m.put("slaBasis", "BUSINESS_HOURS");
            }
        }
        d = d.withData(m);
        if (config.bool(CrmA1Config.AUTO_ROUTE, null) && Data.str(m, "queue") != null && Data.str(m, "assignee") == null) d = route(d, Data.str(m, "queue"));
        return d;
    }

    BusinessTime calendar(String code) {
        if (code == null) return null;
        Doc c = store().find("ref." + CrmA1Types.CALENDAR, code).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.Invalid("Business calendar '" + code + "' is not active."));
        try { return BusinessTime.parse(Data.str(c.data(), "workdays"), Data.str(c.data(), "startTime"), Data.str(c.data(), "endTime"), Data.str(c.data(), "zone"), Data.str(c.data(), "holidays")); }
        catch (IllegalArgumentException e) { throw new PlatformException.Invalid(e.getMessage()); }
    }

    Doc queue(String code) { return store().find("ref." + CrmA1Types.QUEUE, code).filter(q -> "ACTIVE".equals(q.status())).orElseThrow(() -> new PlatformException.Invalid("Ticket queue '" + code + "' is not active.")); }

    Doc route(Doc t, String queueCode) {
        Doc q = queue(queueCode);
        t = t.put("queue", queueCode);
        if (!"LEAST_LOADED".equals(Data.str(q.data(), "strategy")) || Data.str(q.data(), "members") == null) return t;
        String best = null; long bestLoad = Long.MAX_VALUE;
        for (String mem : Arrays.stream(Data.str(q.data(), "members").split("[,\\s]+")).filter(s -> !s.isBlank()).sorted().toList()) {
            long load = 0;
            for (String st : new String[] {"OPEN", "IN_PROGRESS", "WAITING_CUSTOMER"}) load += store().list(RecordStore.Query.of(CrmDocTypes.TICKET).status(st).data("assignee", mem).limit(1000)).size();
            if (load < bestLoad) { best = mem; bestLoad = load; }
        }
        return best == null ? t : t.put("assignee", best);
    }

    public Doc ticketTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        Instant now = Instant.now(clock);
        switch (action) {
            case "wait": return d.put("pausedAt", now.toString());
            case "resume": return resume(d, now);
            case "assign": {
                String as = Data.str(p, "assignee"), q = Data.str(p, "queue");
                if (as == null && q == null) throw new PlatformException.Invalid("Give an agent, a queue or both.");
                if (q != null) d = d.put("queue", q);
                if (as != null) return d.put("assignee", as);
                return route(d, q);
            }
            case "escalate": {
                String q = Data.str(d.data(), "queue");
                String to = q == null ? null : Data.str(queue(q).data(), "escalateTo");
                if (to == null) throw new PlatformException.Invalid("The ticket has no queue with an escalation target; set one in Admin Console, Module configuration, Ticket queues.");
                audit.record(AuditEvent.of(by.username(), "crm", "escalate", CrmDocTypes.TICKET, d.number()).withDetail("to " + to + ": " + Data.str(p, "reason")));
                events.publish("crm.ticket.escalated", d.companyCode(), Data.mapOf("number", d.number(), "to", to, "level", Data.lng(d.data(), "escalationLevel") + 1));
                return d.put("assignee", to).put("escalationLevel", Data.lng(d.data(), "escalationLevel") + 1);
            }
            case "resolve": return charge(d, p);
            default: return d;
        }
    }

    private Doc resume(Doc d, Instant now) {
        String paused = Data.str(d.data(), "pausedAt");
        if (paused == null) return d;
        Instant from = Instant.parse(paused);
        BusinessTime bt = null;
        if ("BUSINESS_HOURS".equals(Data.str(d.data(), "slaBasis"))) {
            Doc pol = store().find("ref." + CrmDocTypes.SLA_POLICY, Data.str(d.data(), "slaPolicy")).orElse(null);
            if (pol != null) bt = calendar(Data.str(pol.data(), "calendar"));
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.remove("pausedAt");
        long shiftedMinutes = bt != null ? bt.between(from, now) : Duration.between(from, now).toMinutes();
        for (String k : new String[] {"respondBy", "resolveBy"}) {
            if (Data.str(m, k) == null || (k.equals("respondBy") && Data.str(m, "firstResponseAt") != null)) continue;
            Instant by = Instant.parse(Data.str(m, k));
            m.put(k, (bt != null ? bt.add(by, shiftedMinutes) : by.plus(Duration.ofMinutes(shiftedMinutes))).toString());
        }
        m.put("pausedMinutes", Data.lng(m, "pausedMinutes") + shiftedMinutes);
        return d.withData(m);
    }

    private Doc charge(Doc d, Map<String, Object> p) {
        long mins = p.get("minutesSpent") == null ? 0 : Data.lng(p, "minutesSpent");
        if (mins < 0) throw new PlatformException.Invalid("Minutes spent must not be negative.");
        String ent = Data.str(d.data(), "entitlement");
        if (mins == 0 || ent == null) return d.put("minutesSpent", Data.lng(d.data(), "minutesSpent") + mins);
        Doc e = store().findForUpdate(CrmA1Types.ENTITLEMENT, ent).orElseThrow();
        long used = Data.lng(e.data(), "minutesUsed") + mins;
        if (e.data().get("hoursBucketMinutes") != null && used > Data.lng(e.data(), "hoursBucketMinutes") && config.bool(CrmA1Config.ENT_BLOCK, null))
            throw new PlatformException.Invalid("Entitlement " + ent + " has only " + (Data.lng(e.data(), "hoursBucketMinutes") - Data.lng(e.data(), "minutesUsed")) + " minutes left; " + mins + " were booked.");
        if (!store().update(e.put("minutesUsed", used))) throw new PlatformException.Conflict("Entitlement " + ent + " was changed meanwhile; try again.");
        return d.put("minutesSpent", Data.lng(d.data(), "minutesSpent") + mins).put("entitlementCharged", mins);
    }

    /** Open tickets per agent and queue, for workload balancing. */
    public List<Map<String, Object>> workload() {
        Map<String, long[]> by = new java.util.TreeMap<>();
        for (String st : new String[] {"OPEN", "IN_PROGRESS", "WAITING_CUSTOMER"})
            for (Doc t : store().list(RecordStore.Query.of(CrmDocTypes.TICKET).status(st).limit(5000)))
                by.computeIfAbsent(String.valueOf(Data.str(t.data(), "queue")) + "|" + String.valueOf(Data.str(t.data(), "assignee")), k -> new long[1])[0]++;
        List<Map<String, Object>> out = new ArrayList<>();
        by.forEach((k, v) -> { String[] a = k.split("\\|", -1); out.add(Data.mapOf("queue", a[0].equals("null") ? null : a[0], "assignee", a[1].equals("null") ? null : a[1], "open", v[0])); });
        return out;
    }

    // ---- quotes (CRM-020) --------------------------------------------------------------------------------------------------------------------

    public Doc quoteBeforeSave(Doc d, boolean creating) {
        Doc opp = store().find(CrmDocTypes.OPPORTUNITY, Data.str(d.data(), "opportunity")).orElseThrow(() -> new PlatformException.Invalid("Opportunity " + Data.str(d.data(), "opportunity") + " does not exist."));
        if (creating && !"OPEN".equals(opp.status())) throw new PlatformException.Invalid("A quote is made for an open opportunity; " + opp.number() + " is " + opp.status() + ".");
        if (opp.partnerId() == null) throw new PlatformException.Invalid("Set the customer account on the opportunity first.");
        long bp = d.data().get("discountBp") == null ? 0 : Data.lng(d.data(), "discountBp");
        if (bp < 0 || bp > 10000) throw new PlatformException.Invalid("The discount must be between 0 and 10000 basis points.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) throw new PlatformException.Invalid("A quote needs at least one line.");
        long sub = 0; int i = 0; List<String> errs = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            i++;
            long q = Qty.milli(l.get("qty"));
            if (q <= 0) errs.add("Line " + i + ": the quantity must be positive.");
            if (Data.lng(l, "unitPrice") < 0) errs.add("Line " + i + ": the price must not be negative.");
            l.put("qtyMilli", q); long v = Qty.value(q, Data.lng(l, "unitPrice")); l.put("netAmount", v); sub += v;
        }
        if (!errs.isEmpty()) throw new PlatformException.Invalid(errs);
        long total = Math.round(sub * (10000 - bp) / 10000.0);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("customer", opp.partnerId()); m.put("currency", Data.str(opp.data(), "currency")); m.put("subtotal", sub); m.put("totalNet", total); m.put("lines", lines);
        if (creating) {
            long ver = 1;
            for (Doc x : store().list(RecordStore.Query.of(CrmA1Types.QUOTE).data("opportunity", opp.number()).limit(500))) {
                ver = Math.max(ver, Data.lng(x.data(), "version") + 1);
                if (List.of("DRAFT", "SENT").contains(x.status())) store().update(x.withStatus("SUPERSEDED"));
            }
            m.put("version", ver);
        }
        return d.withData(m).withPartner(opp.partnerId()).withCurrency(Data.str(opp.data(), "currency")).withAmount(total);
    }

    public boolean quoteNeedsApproval(Doc d, String action) {
        long limit = config.number(CrmA1Config.QUOTE_APPROVAL_BP, null);
        return "send".equals(action) && limit > 0 && Data.lng(d.data(), "discountBp") > limit;
    }

    public Doc quoteTransition(Doc d, String action, Map<String, Object> p) {
        if ("accept".equals(action)) return d.put("acceptedBy", Data.str(p, "acceptedBy")).put("acceptedAt", Instant.now(clock).toString()).put("customerReference", Data.str(p, "reference"));
        if ("reject".equals(action)) return d.put("rejectedReason", Data.str(p, "reason"));
        if ("send".equals(action)) {
            String until = Data.str(d.data(), "validUntil");
            if (until != null && LocalDate.parse(until).isBefore(LocalDate.now(clock))) throw new PlatformException.Invalid("The quote's validity has passed; change 'Valid until' first.");
            return d.put("sentAt", Instant.now(clock).toString());
        }
        return d;
    }

}
