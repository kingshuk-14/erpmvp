package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.CustomerCases;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The tickets of a portal customer (CRM-007), behind the SPI {@code sd.api.CustomerCases}. Tickets are created through the document engine (so SLA deadlines and numbering
 * follow the normal rules) with a derived principal that holds only the ticket permissions; the customer is always the one the portal login belongs to, never a request
 * value. The thread is made of TICKETMSG documents; staff can add internal notes (field internal), which are left out of what the customer sees.
 */
@Service
public class CustomerCasesService implements CustomerCases {
    private static final Set<String> ENGINE_PERMISSIONS = Set.of("crm.ticket.read", "crm.ticket.create", "crm.ticket.work");
    private final DocEngine engine;
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;

    public CustomerCasesService(DocEngine engine, RecordStores stores, NumberingApi numbering, AuditLog audit, Clock clock) {
        this.engine = engine;
        this.stores = stores;
        this.numbering = numbering;
        this.audit = audit;
        this.clock = clock;
    }

    private RecordStore store() { return stores.of("crm"); }

    private Principal derived(String username) {
        return new Principal("portal:" + username, username, username, ENGINE_PERMISSIONS, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
    }

    private Doc own(String customer, String number) {
        Doc t = store().find(CrmDocTypes.TICKET, number).orElse(null);
        if (t == null || customer == null || !customer.equals(t.partnerId())) throw new PlatformException.NotFound("Ticket " + number + " not found.");
        return t;
    }

    /** Document data plus derived values; the portal service projects it through the field matrix, so an unlisted ticket field never reaches the customer. */
    private Map<String, Object> summary(Doc t) {
        Map<String, Object> src = new LinkedHashMap<>(t.data());
        src.putAll(Data.mapOf("number", t.number(), "subject", Data.str(t.data(), "subject"), "status", t.status(), "priority", Data.str(t.data(), "priority"), "openedAt", Data.str(t.data(), "openedAt"),
                "resolvedAt", Data.str(t.data(), "resolvedAt"), "resolution", Data.str(t.data(), "resolution")));
        return src;
    }

    /** Deny by default: a message is shown only when it is explicitly the customer's own or an agent's reply and not flagged internal. */
    private static boolean customerVisible(Doc m) {
        String from = Data.str(m.data(), "from");
        return ("CUSTOMER".equals(from) || "AGENT".equals(from)) && !Data.bool(m.data(), "internal");
    }

    @Override
    public List<Map<String, Object>> tickets(String customer) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (customer == null) return out;
        for (Doc t : store().list(RecordStore.Query.of(CrmDocTypes.TICKET).partner(customer).limit(10_000))) out.add(summary(t));
        out.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("openedAt"))).reversed());
        return out;
    }

    @Override
    public Map<String, Object> ticket(String customer, String number) {
        Doc t = own(customer, number);
        Map<String, Object> out = new LinkedHashMap<>(summary(t));
        out.put("description", Data.str(t.data(), "description"));
        List<Map<String, Object>> thread = new ArrayList<>();
        List<Doc> msgs = new ArrayList<>(store().list(RecordStore.Query.of(CrmDocTypes.TICKETMSG).data("ticket", number).limit(10_000)));
        msgs.sort(Comparator.comparing(Doc::createdAt).thenComparing(Doc::number));
        for (Doc m : msgs) if (customerVisible(m)) thread.add(Data.mapOf("number", m.number(), "from", Data.str(m.data(), "from"), "author", Data.str(m.data(), "author"), "text", Data.str(m.data(), "text"), "at", m.createdAt().toString()));
        out.put("thread", thread);
        return out;
    }

    @Override
    public Map<String, Object> open(String customer, String username, String subject, String description, String priority) {
        if (customer == null) throw new PlatformException.Forbidden("This login is not linked to a customer.");
        if (subject == null || subject.isBlank()) throw new PlatformException.Invalid("Give the ticket a subject.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("subject", cut(subject, 200));
        h.put("customer", customer);
        h.put("priority", priority == null || priority.isBlank() ? "MEDIUM" : priority.trim().toUpperCase());
        if (description != null && !description.isBlank()) h.put("description", cut(description, 4000));
        h.put("channel", "PORTAL");
        h.put("raisedBy", username);
        Doc t = engine.create("crm", CrmDocTypes.TICKET, h, null, derived(username));
        audit.record(AuditEvent.of(username, "crm", "TICKET_RAISED_IN_PORTAL", "CRM_TICKET", t.number()));
        return ticket(customer, t.number());
    }

    @Override
    public Map<String, Object> reply(String customer, String number, String username, String text) {
        Doc t = own(customer, number);
        if (text == null || text.isBlank()) throw new PlatformException.Invalid("Write a message.");
        if ("CLOSED".equals(t.status())) throw new PlatformException.Conflict("Ticket " + number + " is closed; raise a new ticket.");
        if ("RESOLVED".equals(t.status())) engine.transition("crm", CrmDocTypes.TICKET, number, "reopen", Map.of(), derived(username));
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        store().insert(new Doc(0, CrmDocTypes.TICKETMSG, numbering.next("CRM_" + CrmDocTypes.TICKETMSG, "*", 0), null, "POSTED", customer, null, null, 0,
                Data.mapOf("ticket", number, "text", cut(text, 4000), "from", "CUSTOMER", "author", username), username, at, username, at, 0));
        audit.record(AuditEvent.of(username, "crm", "TICKET_CUSTOMER_REPLY", "CRM_TICKET", number));
        return ticket(customer, number);
    }

    private static String cut(String v, int n) { return v.length() <= n ? v : v.substring(0, n); }
}
