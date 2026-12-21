package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW4;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Wave W4 CRM: sending the satisfaction survey of a resolved ticket (CRM-040). A person presses send; one survey per ticket; the result is recorded as before (CSAT document). */
@Service
public class CrmW4Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final MailApi mail;
    private final MasterDataDirectory md;
    private final AuditLog audit;
    private final Clock clock;

    public CrmW4Service(RecordStores stores, ConfigApi config, MailApi mail, MasterDataDirectory md, AuditLog audit, Clock clock) { this.stores = stores; this.config = config; this.mail = mail; this.md = md; this.audit = audit; this.clock = clock; }

    private RecordStore crm() { return stores.of("crm"); }

    private void requireOn() { if (!config.bool(CrmW4.CFG_SURVEY_SEND, null)) throw new PlatformException.Conflict("Sending the satisfaction survey is switched off (configuration " + CrmW4.CFG_SURVEY_SEND + ")."); }

    private boolean answered(String ticket) { return !crm().list(RecordStore.Query.of(CrmB2.CSAT).data("ticket", ticket).limit(1)).isEmpty(); }

    /** Resolved or closed tickets that have no survey sent and no result recorded, with the address the survey would go to (blank = none known). */
    public List<Map<String, Object>> pending() {
        requireOn();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String st : new String[] {"RESOLVED", "CLOSED"})
            for (Doc t : crm().list(RecordStore.Query.of(CrmDocTypes.TICKET).status(st).limit(100_000))) {
                if (Data.str(t.data(), "surveySentAt") != null || answered(t.number())) continue;
                out.add(Data.mapOf("ticket", t.number(), "subject", Data.str(t.data(), "subject"), "customer", Data.str(t.data(), "customer"), "status", t.status(), "address", address(t, null)));
            }
        return out;
    }

    private String address(Doc ticket, String typed) {
        if (typed != null && !typed.isBlank()) return typed.trim();
        String c = Data.str(ticket.data(), "customer");
        return c == null ? null : md.partnerCard(c).map(MasterDataDirectory.PartnerCard::email).filter(e -> e != null && !e.isBlank()).orElse(null);
    }

    private static String fill(String s, Map<String, String> v) { String r = s; for (var e : v.entrySet()) r = r.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue()); return r; }

    /** Sends the survey of one ticket to the typed address or the customer's address in master data. Returns whether the provider transmitted it and where it went. */
    @Transactional
    public Map<String, Object> send(String ticket, String to, Principal by) {
        requireOn();
        Doc t = crm().find(CrmDocTypes.TICKET, ticket).orElseThrow(() -> new PlatformException.NotFound("Ticket " + ticket + " does not exist."));
        if (!List.of("RESOLVED", "CLOSED").contains(t.status())) throw new PlatformException.Invalid("Ticket " + ticket + " is " + t.status() + "; the survey is sent after it is resolved.");
        if (Data.str(t.data(), "surveySentAt") != null) throw new PlatformException.Conflict("The survey of ticket " + ticket + " was already sent on " + Data.str(t.data(), "surveySentAt") + ".");
        if (answered(ticket)) throw new PlatformException.Conflict("A satisfaction result is already recorded for ticket " + ticket + ".");
        String addr = address(t, to);
        if (addr == null || !addr.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new PlatformException.Invalid("No valid e-mail address for the survey of ticket " + ticket + ": give one, or add it to the customer in Master data.");
        String name = Data.str(t.data(), "customer") == null ? "" : md.partnerCard(Data.str(t.data(), "customer")).map(MasterDataDirectory.PartnerCard::name).orElse("");
        String url = config.string(CrmW4.CFG_SURVEY_URL, null);
        Map<String, String> v = new LinkedHashMap<>();
        v.put("ticket", ticket); v.put("subject", Data.str(t.data(), "subject")); v.put("name", name); v.put("link", url == null || url.isBlank() ? "" : url.replace("{ticket}", ticket));
        String subject = config.string(CrmW4.CFG_SURVEY_SUBJECT, null), body = config.string(CrmW4.CFG_SURVEY_BODY, null);
        subject = fill(subject == null || subject.isBlank() ? "How did we do on ticket {ticket}?" : subject, v);
        body = fill(body == null || body.isBlank() ? "Your ticket {ticket} ({subject}) has been resolved.\n\nHow likely are you to recommend us, from 0 (not likely) to 10 (very likely)? Please reply to this e-mail with your score and any comment.\n{link}" : body, v);
        MailResult r = mail.send(MailRequest.byPerson(MailDocTypes.SALES_DOCUMENT, List.of(addr.toLowerCase(Locale.ROOT)), subject, body, "CRM_TICKET", ticket, by.username(), null, "crm-survey-" + ticket));
        if (r.transmitted()) {
            Doc cur = crm().findForUpdate(CrmDocTypes.TICKET, ticket).orElse(t);
            Map<String, Object> m = new LinkedHashMap<>(cur.data());
            m.put("surveySentAt", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString()); m.put("surveyTo", addr); m.put("surveySentBy", by.username());
            crm().update(cur.withData(m));
            audit.record(AuditEvent.of(by.username(), "crm", "SURVEY_SENT", "CRM_TICKET", ticket).withDetail("sent to " + addr));
        }
        return Data.mapOf("ticket", ticket, "sent", r.transmitted(), "to", addr, "detail", r.detail() == null || r.detail().isBlank() ? r.status() : r.detail());
    }
}
