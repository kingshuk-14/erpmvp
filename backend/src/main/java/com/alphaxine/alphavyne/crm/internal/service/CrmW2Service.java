package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.ServiceBillingApi;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wave W2 CRM rules: marketing consent, data-subject export and erasure (CRM-008), lead intake from forms, webhooks and e-mail (CRM-011), replies from canned responses (CRM-036), time and cost on tickets billed through Sales
 * (CRM-039), target groups and mailings with opt-out (CRM-030). Every rule runs only while its switch is on.
 */
@Service
public class CrmW2Service {
    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("[^@\\s<>]+@[^@\\s<>]+\\.[^@\\s<>]+");
    private final RecordStores stores;
    private final ConfigApi config;
    private final Supplier<DocEngine> engines;
    private final Clock clock;
    private final EventPublisher events;
    private final MasterDataDirectory md;
    private final MailApi mail;
    private final ServiceBillingApi billing;
    private final AuditLog audit;

    @Autowired
    public CrmW2Service(RecordStores stores, ConfigApi config, @org.springframework.context.annotation.Lazy DocEngine engine, Clock clock, EventPublisher events, MasterDataDirectory md, MailApi mail, ServiceBillingApi billing, AuditLog audit) {
        this(stores, config, () -> engine, clock, events, md, mail, billing, audit);
    }

    public CrmW2Service(RecordStores stores, ConfigApi config, Supplier<DocEngine> engines, Clock clock, EventPublisher events, MasterDataDirectory md, MailApi mail, ServiceBillingApi billing, AuditLog audit) {
        this.stores = stores; this.config = config; this.engines = engines; this.clock = clock; this.events = events; this.md = md; this.mail = mail; this.billing = billing; this.audit = audit;
    }

    private java.util.List<com.alphaxine.alphavyne.crm.api.CrmFiles> files = java.util.List.of();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setFiles(java.util.List<com.alphaxine.alphavyne.crm.api.CrmFiles> files) { this.files = files; }

    private RecordStore crm() { return stores.of("crm"); }

    private DocEngine engine() { return engines.get(); }

    private LocalDate today() { return LocalDate.now(clock); }

    private long numberOr(String key, long dflt) { long v = config.number(key, null); return v > 0 ? v : dflt; }

    private static String lower(String s) { return s == null ? null : s.trim().toLowerCase(Locale.ROOT); }

    private static List<String> csv(String s) {
        List<String> out = new ArrayList<>();
        if (s != null) for (String x : s.split("[,\\n]")) if (!x.trim().isEmpty()) out.add(x.trim());
        return out;
    }

    // ---- CRM-008 consent ------------------------------------------------------------------------------------------------------------------------

    /** Lead or contact on save: the consent date follows a change of consent; OPT_IN names its source. Only while crm.consent.enabled is on. */
    public Doc consentSave(Doc d, boolean creating) {
        if (!config.bool(CrmW2.CFG_CONSENT, null)) return d;
        String now = Data.str(d.data(), "consent");
        if (now != null && java.util.Arrays.stream(CrmW2.CONSENT).noneMatch(now::equals)) throw new PlatformException.Invalid("Consent must be one of UNKNOWN, OPT_IN, OPT_OUT.");
        String before = creating ? null : crm().find(d.kind(), d.number()).map(o -> Data.str(o.data(), "consent")).orElse(null);
        if ("OPT_IN".equals(now) && config.bool(CrmW2.CFG_CONSENT_SOURCE, null) && Data.str(d.data(), "consentSource") == null) throw new PlatformException.Invalid("Name where the consent was given (consent source).");
        boolean changed = !java.util.Objects.equals(now == null ? "UNKNOWN" : now, before == null ? "UNKNOWN" : before);
        return changed && now != null ? d.put("consentAt", today().toString()) : d;
    }

    /** Records an opt-out for every lead and contact with the address (or the one named record). Works even while crm.consent.enabled is off, because an opt-out must always be honoured. */
    @Transactional
    public Map<String, Object> optOut(String email, String reason, Principal by) {
        String e = lower(email);
        if (e == null || !EMAIL.matcher(e).matches()) throw new PlatformException.Invalid("Give a valid e-mail address.");
        List<String> done = new ArrayList<>();
        for (String kind : List.of(CrmDocTypes.LEAD, CrmDocTypes.CONTACT)) {
            for (Doc d : crm().list(RecordStore.Query.of(kind).limit(20000))) {
                if (!e.equals(lower(Data.str(d.data(), "email"))) || "OPT_OUT".equals(Data.str(d.data(), "consent"))) continue;
                crm().update(d.put("consent", "OPT_OUT").put("consentAt", today().toString()).put("consentSource", reason == null || reason.isBlank() ? "opt-out" : reason));
                done.add(kind + " " + d.number());
            }
        }
        audit.record(AuditEvent.of(by.username(), "crm", "OPT_OUT", "CRM_PERSON", e).withDetail(String.join(", ", done)));
        return Data.mapOf("email", e, "updated", done);
    }

    private List<Doc> peopleWith(String email, String number) {
        List<Doc> out = new ArrayList<>();
        String e = lower(email);
        for (String kind : List.of(CrmDocTypes.LEAD, CrmDocTypes.CONTACT)) {
            for (Doc d : crm().list(RecordStore.Query.of(kind).limit(20000))) {
                if ((e != null && e.equals(lower(Data.str(d.data(), "email")))) || (number != null && number.equals(d.number()))) out.add(d);
            }
        }
        return out;
    }

    /** Everything held about one person: leads, contacts, activities on those leads, touches. Read only. */
    public Map<String, Object> subjectExport(String email, String number, Principal by) {
        if ((email == null || email.isBlank()) && (number == null || number.isBlank())) throw new PlatformException.Invalid("Give an e-mail address or a lead or contact number.");
        List<Doc> people = peopleWith(email, number);
        List<Object> rows = new ArrayList<>();
        for (Doc d : people) rows.add(Data.mapOf("kind", d.kind(), "number", d.number(), "status", d.status(), "data", d.data()));
        List<Object> acts = new ArrayList<>(), touches = new ArrayList<>();
        for (Doc a : crm().list(RecordStore.Query.of(CrmDocTypes.ACTIVITY).limit(20000))) for (Doc p : people) if (p.kind().equals(Data.str(a.data(), "relatedKind")) && p.number().equals(Data.str(a.data(), "relatedNumber"))) acts.add(Data.mapOf("number", a.number(), "data", a.data()));
        for (Doc t : crm().list(RecordStore.Query.of(CrmDocTypes.TOUCH).limit(20000))) for (Doc p : people) if (CrmDocTypes.LEAD.equals(p.kind()) && p.number().equals(Data.str(t.data(), "lead"))) touches.add(Data.mapOf("number", t.number(), "data", t.data()));
        audit.record(AuditEvent.of(by.username(), "crm", "SUBJECT_EXPORT", "CRM_PERSON", email == null ? number : email).withDetail(people.size() + " records"));
        return Data.mapOf("subject", email == null ? number : email, "records", rows, "activities", acts, "touches", touches);
    }

    /** Erases the personal fields of the person's leads and contacts (the records stay, so opportunities and tickets keep their references). Only while crm.subject.erase_enabled is on. */
    @Transactional
    public Map<String, Object> subjectErase(String email, String number, String reason, Principal by) {
        if (!config.bool(CrmW2.CFG_ERASE, null)) throw new PlatformException.Conflict("Erasure is switched off (configuration " + CrmW2.CFG_ERASE + ").");
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("Give the reason (for example the request reference).");
        if ((email == null || email.isBlank()) && (number == null || number.isBlank())) throw new PlatformException.Invalid("Give an e-mail address or a lead or contact number.");
        List<String> done = new ArrayList<>();
        for (Doc d : peopleWith(email, number)) {
            if (Data.str(d.data(), "erasedAt") != null) continue;
            Map<String, Object> x = new LinkedHashMap<>(d.data());
            for (String k : List.of("name", "organisation", "email", "phone", "note", "role", "consentSource")) x.remove(k);
            x.put("name", "Erased person"); x.put("erasedAt", today().toString()); x.put("consent", "OPT_OUT");
            Doc e = d.withData(x);
            if (CrmDocTypes.CONTACT.equals(d.kind())) e = e.withStatus("INACTIVE");
            crm().update(e);
            done.add(d.kind() + " " + d.number());
        }
        audit.record(AuditEvent.of(by.username(), "crm", "SUBJECT_ERASE", "CRM_PERSON", email == null ? number : email).withDetail(reason + ": " + String.join(", ", done)));
        return Data.mapOf("erased", done);
    }

    // ---- CRM-011 lead intake ------------------------------------------------------------------------------------------------------------------

    public record Intake(String form, String name, String organisation, String email, String phone, String note, String source, String campaign, Boolean consent, String consentSource) {}

    private Doc openLeadWithEmail(String email) {
        for (Doc l : crm().list(RecordStore.Query.of(CrmDocTypes.LEAD).limit(20000))) if (("NEW".equals(l.status()) || "QUALIFIED".equals(l.status())) && email.equals(lower(Data.str(l.data(), "email")))) return l;
        return null;
    }

    /** Creates a lead from a web form, a webhook or an e-mail. A second request from the same address while a lead is open only counts on that lead. Needs crm.intake.enabled. */
    @Transactional
    public Map<String, Object> intake(Intake r, Principal by) {
        if (!config.bool(CrmW2.CFG_INTAKE, null)) throw new PlatformException.Conflict("Lead intake is switched off (configuration " + CrmW2.CFG_INTAKE + ").");
        String email = lower(r.email());
        if (email == null && (r.phone() == null || r.phone().isBlank())) throw new PlatformException.Invalid("Give an e-mail address or a phone number.");
        if (email != null && !EMAIL.matcher(email).matches()) throw new PlatformException.Invalid("The e-mail address '" + r.email() + "' is not valid.");
        Doc form = r.form() == null || r.form().isBlank() ? null : crm().find("ref." + CrmW2.WEB_FORM, r.form()).filter(f -> "ACTIVE".equals(f.status())).orElseThrow(() -> new PlatformException.Invalid("Web form " + r.form() + " does not exist or is not active."));
        if (form != null && Data.bool(form.data(), "consentRequired") && !Boolean.TRUE.equals(r.consent())) throw new PlatformException.Invalid("This form needs the visitor's consent.");
        if (email != null) {
            Doc open = openLeadWithEmail(email);
            if (open != null) {
                crm().update(open.put("intakeCount", Data.lng(open.data(), "intakeCount") + 1));
                return Data.mapOf("lead", open.number(), "duplicate", true);
            }
        }
        String source = firstNonBlank(r.source(), form == null ? null : Data.str(form.data(), "source"), config.string(CrmW2.CFG_INTAKE_SOURCE, null), "WEB");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("name", r.name() == null || r.name().isBlank() ? (email == null ? r.phone() : email) : r.name().trim()); h.put("source", source);
        if (r.organisation() != null && !r.organisation().isBlank()) h.put("organisation", r.organisation().trim());
        if (email != null) h.put("email", email);
        if (r.phone() != null && !r.phone().isBlank()) h.put("phone", r.phone().trim());
        if (r.note() != null && !r.note().isBlank()) h.put("note", r.note().length() > 2000 ? r.note().substring(0, 2000) : r.note());
        String campaign = firstNonBlank(r.campaign(), form == null ? null : Data.str(form.data(), "campaign"));
        if (campaign != null) h.put("campaign", campaign);
        if (form != null) { h.put("intakeForm", form.number()); if (Data.str(form.data(), "owner") != null) h.put("owner", Data.str(form.data(), "owner")); if (Data.str(form.data(), "industry") != null) h.put("industry", Data.str(form.data(), "industry")); }
        if (Boolean.TRUE.equals(r.consent())) { h.put("consent", "OPT_IN"); h.put("consentSource", firstNonBlank(r.consentSource(), form == null ? null : Data.str(form.data(), "consentSource"), form == null ? "intake" : "web form " + form.number())); }
        Doc lead = engine().create("crm", CrmDocTypes.LEAD, h, null, by);
        events.publish("crm.lead.intake", lead.companyCode(), Data.mapOf("number", lead.number(), "form", form == null ? "" : form.number()));
        return Data.mapOf("lead", lead.number(), "duplicate", false);
    }

    /** E-mail to lead: the sender ("Name <address>" or an address), the subject and the text become a lead. */
    @Transactional
    public Map<String, Object> fromEmail(String from, String subject, String body, String form, Principal by) {
        if (from == null || from.isBlank()) throw new PlatformException.Invalid("Give the sender.");
        var m = java.util.regex.Pattern.compile("^\\s*\"?([^\"<]*?)\"?\\s*<([^>]+)>\\s*$").matcher(from);
        String name = null, address = from.trim();
        if (m.matches()) { name = m.group(1).trim(); address = m.group(2).trim(); }
        String note = (subject == null ? "" : subject.trim()) + (body == null || body.isBlank() ? "" : "\n" + body.trim());
        return intake(new Intake(form, name == null || name.isBlank() ? null : name, null, address, null, note.isBlank() ? null : note, null, null, null, null), by);
    }

    private static String firstNonBlank(String... v) { for (String s : v) if (s != null && !s.isBlank()) return s; return null; }

    // ---- CRM-036 replies from canned responses --------------------------------------------------------------------------------------------

    /** Writes a ticket message from a canned response; {ticket}, {subject}, {customer} and {agent} are replaced. */
    @Transactional
    public Doc replyFromTemplate(String ticket, String template, boolean internal, Principal by) {
        if (!config.bool(CrmW2.CFG_TEMPLATE_REPLY, null)) throw new PlatformException.Conflict("Replies from canned responses are switched off (configuration " + CrmW2.CFG_TEMPLATE_REPLY + ").");
        Doc t = crm().find(CrmDocTypes.TICKET, ticket).orElseThrow(() -> new PlatformException.Invalid("Ticket " + ticket + " does not exist."));
        Doc c = crm().find("ref." + CrmW1.CANNED_REPLY, template).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.Invalid("Canned response " + template + " does not exist or is not active."));
        String cat = Data.str(c.data(), "category");
        if (cat != null && !cat.isBlank() && !cat.equalsIgnoreCase(String.valueOf(Data.str(t.data(), "category")))) throw new PlatformException.Invalid("Canned response " + template + " is for category " + cat + ".");
        String customer = t.partnerId() == null || md == null ? "" : md.partnerCard(t.partnerId()).map(MasterDataDirectory.PartnerCard::name).orElse("");
        String text = Data.str(c.data(), "body").replace("{ticket}", t.number()).replace("{subject}", String.valueOf(Data.str(t.data(), "subject"))).replace("{customer}", customer).replace("{agent}", by.displayName() == null ? by.username() : by.displayName());
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("ticket", t.number()); h.put("text", text); h.put("internal", internal);
        return engine().create("crm", CrmDocTypes.TICKETMSG, h, null, by);
    }

    // ---- CRM-039 time and cost on tickets -----------------------------------------------------------------------------------------------------

    /** Time entry on save: the customer comes from the ticket; the rate valid on the date (the customer's own beats the general one) fixes the currency and the hourly rate. */
    public Doc timeSave(Doc d, Principal by, boolean creating) {
        if (!config.bool(CrmW2.CFG_TIME, null)) throw new PlatformException.Conflict("Time on tickets is switched off (configuration " + CrmW2.CFG_TIME + ").");
        Doc t = crm().find(CrmDocTypes.TICKET, Data.str(d.data(), "ticket")).orElseThrow(() -> new PlatformException.Invalid("Ticket " + Data.str(d.data(), "ticket") + " does not exist."));
        long min = Data.lng(d.data(), "minutes");
        if (min <= 0 || min > 24 * 60) throw new PlatformException.Invalid("Minutes must be between 1 and 1440.");
        Doc x = d.withPartner(t.partnerId()).put("customer", t.partnerId());
        if (Data.str(x.data(), "agent") == null) x = x.put("agent", by.username());
        if (x.data().get("billable") == null) x = x.put("billable", true);
        String rate = Data.str(x.data(), "rate");
        if (rate != null) {
            Doc r = rateFor(rate, t.partnerId(), LocalDate.parse(Data.str(x.data(), "workDate")));
            x = x.put("ratePerHour", Data.lng(r.data(), "ratePerHour")).put("currency", Data.str(r.data(), "currency")).withCurrency(Data.str(r.data(), "currency"));
        } else if (Data.bool(x.data(), "billable")) throw new PlatformException.Invalid("Name the service rate of billable time, or untick billable.");
        return x;
    }

    private Doc rateFor(String code, String customer, LocalDate on) {
        Doc r = crm().find("ref." + CrmW2.SERVICE_RATE, code).filter(x -> "ACTIVE".equals(x.status())).orElseThrow(() -> new PlatformException.Invalid("Service rate " + code + " does not exist or is not active."));
        String c = Data.str(r.data(), "customer");
        if (c != null && !c.equals(customer)) throw new PlatformException.Invalid("Service rate " + code + " is for customer " + c + ".");
        String from = Data.str(r.data(), "validFrom"), to = Data.str(r.data(), "validTo");
        if ((from != null && on.isBefore(LocalDate.parse(from))) || (to != null && on.isAfter(LocalDate.parse(to)))) throw new PlatformException.Invalid("Service rate " + code + " is not valid on " + on + ".");
        return r;
    }

    /** At approval: minutes inside the entitlement's included minutes are covered (only while crm.tickettime.respect_entitlement is on); the rest is billed at the hourly rate, rounded half up to the minor unit. */
    public Doc timeApprove(Doc d) {
        long min = Data.lng(d.data(), "minutes"), covered = 0;
        if (!Data.bool(d.data(), "billable")) return d.put("coveredMinutes", 0L).put("billableMinutes", 0L).withAmount(0);
        String ticket = Data.str(d.data(), "ticket");
        Doc t = crm().find(CrmDocTypes.TICKET, ticket).orElse(null);
        String ent = t == null ? null : Data.str(t.data(), "entitlement");
        if (ent != null && config.bool(CrmW2.CFG_TIME_ENTITLEMENT, null)) {
            Doc e = crm().find(CrmA1Types.ENTITLEMENT, ent).orElse(null);
            if (e != null && e.data().get("hoursBucketMinutes") != null) {
                long bucket = Data.lng(e.data(), "hoursBucketMinutes"), used = 0;
                for (Doc o : crm().list(RecordStore.Query.of(CrmW2.TICKET_TIME).limit(20000))) {
                    if (o.number().equals(d.number()) || !("APPROVED".equals(o.status()) || "BILLED".equals(o.status()))) continue;
                    Doc ot = crm().find(CrmDocTypes.TICKET, Data.str(o.data(), "ticket")).orElse(null);
                    if (ot != null && ent.equals(Data.str(ot.data(), "entitlement"))) used += Data.lng(o.data(), "coveredMinutes");
                }
                covered = Math.max(0, Math.min(min, bucket - used));
            }
        }
        long billable = min - covered, rate = Data.lng(d.data(), "ratePerHour");
        long amount = java.math.BigInteger.valueOf(rate).multiply(java.math.BigInteger.valueOf(billable)).multiply(java.math.BigInteger.TWO).add(java.math.BigInteger.valueOf(60)).divide(java.math.BigInteger.valueOf(120)).longValueExact();
        return d.put("coveredMinutes", covered).put("billableMinutes", billable).withAmount(amount);
    }

    public record BillResult(String invoice, int entries, long amount, String currency) {}

    /** Bills the approved, billable entries of a ticket (or of a customer when no ticket is given) as one draft service invoice per currency in Sales; the entries become BILLED. Needs sd.service_billing.enabled. */
    @Transactional
    public List<BillResult> bill(String company, String ticket, String customer, Principal by) {
        if (ticket == null && customer == null) throw new PlatformException.Invalid("Give a ticket or a customer.");
        Map<String, List<Doc>> byCurrency = new LinkedHashMap<>();
        for (Doc e : crm().list(RecordStore.Query.of(CrmW2.TICKET_TIME).status("APPROVED").limit(20000))) {
            if (ticket != null && !ticket.equals(Data.str(e.data(), "ticket"))) continue;
            if (customer != null && !customer.equals(e.partnerId())) continue;
            if (Data.lng(e.data(), "billableMinutes") <= 0 || e.amount() <= 0) continue;
            byCurrency.computeIfAbsent(e.currency() + "|" + e.partnerId(), k -> new ArrayList<>()).add(e);
        }
        if (byCurrency.isEmpty()) throw new PlatformException.Invalid("There is no approved billable time to bill.");
        List<BillResult> out = new ArrayList<>();
        for (List<Doc> group : byCurrency.values()) {
            group.sort(Comparator.comparing(Doc::number));
            List<ServiceBillingApi.Line> lines = new ArrayList<>();
            long total = 0;
            for (Doc e : group) {
                long bm = Data.lng(e.data(), "billableMinutes");
                String text = "Ticket " + Data.str(e.data(), "ticket") + ": " + (Data.str(e.data(), "description") == null ? "support" : Data.str(e.data(), "description")) + " (" + Data.str(e.data(), "workDate") + ", " + bm + " min, " + Data.str(e.data(), "agent") + ")";
                lines.add(new ServiceBillingApi.Line(text, Math.round(bm * 1000.0 / 60.0), Data.lng(e.data(), "ratePerHour"), e.amount(), 0, "CRM_TT:" + e.number(), null));
                total += e.amount();
            }
            Doc first = group.get(0);
            String inv = billing.createDraft(new ServiceBillingApi.Draft(company, first.partnerId(), today(), first.currency(), null, null, "CRM_TICKET_TIME", null, ticket == null ? null : ticket, null, null, lines), by);
            for (Doc e : group) crm().update(crm().find(e.kind(), e.number()).orElseThrow().withStatus("BILLED").put("invoice", inv));
            out.add(new BillResult(inv, group.size(), total, first.currency()));
        }
        return out;
    }

    /** Time and cost per ticket or customer in a period: minutes, billable minutes and amount by status and currency. */
    public Map<String, Object> timeReport(String ticket, String customer, LocalDate from, LocalDate to) {
        Map<String, long[]> by = new java.util.TreeMap<>();
        long minutes = 0;
        for (Doc e : crm().list(RecordStore.Query.of(CrmW2.TICKET_TIME).limit(20000))) {
            if (ticket != null && !ticket.isBlank() && !ticket.equals(Data.str(e.data(), "ticket"))) continue;
            if (customer != null && !customer.isBlank() && !customer.equals(e.partnerId())) continue;
            LocalDate w = LocalDate.parse(Data.str(e.data(), "workDate"));
            if ((from != null && w.isBefore(from)) || (to != null && w.isAfter(to))) continue;
            long[] v = by.computeIfAbsent(e.status() + "|" + (e.currency() == null ? "" : e.currency()), k -> new long[4]);
            v[0]++; v[1] += Data.lng(e.data(), "minutes"); v[2] += Data.lng(e.data(), "billableMinutes"); v[3] += e.amount(); minutes += Data.lng(e.data(), "minutes");
        }
        List<Object> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> x : by.entrySet()) { String[] k = x.getKey().split("\\|", -1); rows.add(Data.mapOf("status", k[0], "currency", k[1], "entries", x.getValue()[0], "minutes", x.getValue()[1], "billableMinutes", x.getValue()[2], "amount", x.getValue()[3])); }
        return Data.mapOf("enabled", config.bool(CrmW2.CFG_TIME, null), "totalMinutes", minutes, "rows", rows);
    }

    // ---- CRM-030 target groups and mailings ----------------------------------------------------------------------------------------------------

    private boolean consents(Doc person, String channel) {
        if (!config.bool(CrmW2.CFG_CONSENT, null)) return !"OPT_OUT".equals(Data.str(person.data(), "consent")) && Data.str(person.data(), "erasedAt") == null;
        if (!"OPT_IN".equals(Data.str(person.data(), "consent")) || Data.str(person.data(), "erasedAt") != null) return false;
        List<String> ch = csv(Data.str(person.data(), "consentChannels"));
        return ch.isEmpty() || ch.stream().anyMatch(channel::equalsIgnoreCase);
    }

    private static boolean eq(String want, String have) { return want == null || want.isBlank() || want.equalsIgnoreCase(have); }

    /** The members of a group: people of the chosen audience who match its filters and have an address for the channel and a consent for it; people left out for lack of consent are counted. */
    public Doc refreshGroup(Doc g) {
        String audience = Data.str(g.data(), "audience"), channel = Data.str(g.data(), "channel");
        int max = (int) numberOr(CrmW2.CFG_GROUP_MAX, 5000);
        List<Object> members = new ArrayList<>();
        long excluded = 0;
        List<Doc> pool = new ArrayList<>();
        if (!"CONTACTS".equals(audience)) for (Doc l : crm().list(RecordStore.Query.of(CrmDocTypes.LEAD).limit(50000))) if (("NEW".equals(l.status()) || "QUALIFIED".equals(l.status())) && eq(Data.str(g.data(), "source"), Data.str(l.data(), "source")) && eq(Data.str(g.data(), "industry"), Data.str(l.data(), "industry"))
                && eq(Data.str(g.data(), "territory"), Data.str(l.data(), "territory")) && eq(Data.str(g.data(), "country"), Data.str(l.data(), "country")) && eq(Data.str(g.data(), "region"), Data.str(l.data(), "region")) && Data.str(g.data(), "customer") == null) pool.add(l);
        if (!"LEADS".equals(audience)) for (Doc c : crm().list(RecordStore.Query.of(CrmDocTypes.CONTACT).status("ACTIVE").limit(50000))) {
            if (Data.str(g.data(), "customer") != null && !Data.str(g.data(), "customer").equals(c.partnerId())) continue;
            if (Data.str(g.data(), "source") != null || Data.str(g.data(), "industry") != null || Data.str(g.data(), "territory") != null) continue;   // those filters describe leads
            pool.add(c);
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Doc p : pool) {
            String addr = "EMAIL".equals(channel) ? lower(Data.str(p.data(), "email")) : Data.str(p.data(), "phone");
            if (addr == null || addr.isBlank() || !seen.add(addr)) continue;
            if (!consents(p, channel)) { excluded++; continue; }
            if (members.size() >= max) throw new PlatformException.Invalid("The group has more than " + max + " members (configuration " + CrmW2.CFG_GROUP_MAX + ").");
            members.add(Data.mapOf("kind", p.kind(), "number", p.number(), "name", String.valueOf(Data.str(p.data(), "name")), "address", addr));
        }
        return g.put("members", members).put("memberCount", (long) members.size()).put("excludedCount", excluded).put("refreshedAt", java.time.Instant.now(clock).toString());
    }

    /** Sends the mailing: every member of the group is checked again against the current consent and opt-out, mailed, and a touch is recorded on the campaign. Refused without the configured opt-out wording. */
    public Doc sendMailing(Doc m, Principal by) {
        if (!config.bool(CrmW2.CFG_MAILING, null)) throw new PlatformException.Conflict("Mailings are switched off (configuration " + CrmW2.CFG_MAILING + ").");
        String footer = config.string(CrmW2.CFG_MAILING_FOOTER, null);
        if (footer == null || footer.isBlank()) throw new PlatformException.Conflict("Set the opt-out wording first (configuration " + CrmW2.CFG_MAILING_FOOTER + ").");
        Doc g = crm().find(CrmW2.TARGET_GROUP, Data.str(m.data(), "targetGroup")).orElseThrow(() -> new PlatformException.Invalid("Target group " + Data.str(m.data(), "targetGroup") + " does not exist."));
        if (!"ACTIVE".equals(g.status())) throw new PlatformException.Invalid("Target group " + g.number() + " is " + g.status() + "; activate it first.");
        if (!"EMAIL".equals(Data.str(g.data(), "channel"))) throw new PlatformException.Invalid("Only the e-mail channel can be sent from here; the group is for " + Data.str(g.data(), "channel") + ".");
        Object raw = g.data().get("members");
        List<?> members = raw instanceof List<?> l ? l : List.of();
        long max = numberOr(CrmW2.CFG_MAILING_MAX, 500);
        if (members.size() > max) throw new PlatformException.Invalid("The group has " + members.size() + " members; one mailing may address " + max + " (configuration " + CrmW2.CFG_MAILING_MAX + ").");
        String campaign = Data.str(m.data(), "campaign") != null ? Data.str(m.data(), "campaign") : Data.str(g.data(), "campaign");
        long delivered = 0, suppressed = 0, failed = 0;
        for (Object o : members) {
            @SuppressWarnings("unchecked") Map<String, Object> mem = (Map<String, Object>) o;
            Doc p = crm().find(Data.str(mem, "kind"), Data.str(mem, "number")).orElse(null);
            if (p == null || !consents(p, "EMAIL") || lower(Data.str(p.data(), "email")) == null) { suppressed++; continue; }
            String body = Data.str(m.data(), "body").replace("{name}", String.valueOf(Data.str(p.data(), "name"))) + "\n\n" + footer;
            MailResult r = mail.send(MailRequest.byPerson(MailDocTypes.SALES_DOCUMENT, List.of(lower(Data.str(p.data(), "email"))), Data.str(m.data(), "subject"), body, "CRM_MAILING", m.number(), by.username(), null, "crm-mailing-" + m.number() + "-" + p.number()));
            if (!r.transmitted()) { failed++; continue; }
            delivered++;
            if (campaign != null) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("campaign", campaign); t.put("touchDate", today().toString()); t.put("type", "EMAIL"); t.put("note", "Mailing " + m.number());
                if (CrmDocTypes.LEAD.equals(p.kind())) t.put("lead", p.number()); else t.put("customer", p.partnerId());
                if (CrmDocTypes.LEAD.equals(p.kind()) || p.partnerId() != null) engine().create("crm", CrmDocTypes.TOUCH, t, null, by);
            }
        }
        return m.put("sentOn", today().toString()).put("recipients", (long) members.size()).put("delivered", delivered).put("suppressed", suppressed).put("failed", failed);
    }

    // ---- CRM-036 files on CRM documents -------------------------------------------------------------------------------------------------------------

    private com.alphaxine.alphavyne.crm.api.CrmFiles fileStore() {
        if (!config.bool(CrmW2.CFG_FILES, null)) throw new PlatformException.Conflict("Files on CRM documents are switched off (configuration " + CrmW2.CFG_FILES + ").");
        return files.stream().filter(com.alphaxine.alphavyne.crm.api.CrmFiles::available).findFirst().orElseThrow(() -> new PlatformException.Conflict("File storage is not available yet."));
    }

    public com.alphaxine.alphavyne.crm.api.CrmFiles.FileRef attach(String kind, String number, String name, String contentType, byte[] content, String by) {
        var store = fileStore();
        long max = config.number(CrmW2.CFG_FILES_MAX, null);
        String types = config.string(CrmW2.CFG_FILES_TYPES, null);
        if (max <= 0 || types == null || types.isBlank()) throw new PlatformException.Conflict("Set the largest file size and the accepted content types (" + CrmW2.CFG_FILES_MAX + ", " + CrmW2.CFG_FILES_TYPES + ") before files are accepted.");
        if (content == null || content.length == 0) throw new PlatformException.Invalid("The file is empty.");
        if (content.length > max) throw new PlatformException.Invalid("The file is larger than the " + max + " bytes allowed.");
        if (contentType == null || java.util.Arrays.stream(types.split(",")).map(String::trim).noneMatch(contentType::equalsIgnoreCase)) throw new PlatformException.Invalid("Files of type " + contentType + " are not accepted.");
        if (crm().find(kind, number).isEmpty()) throw new PlatformException.NotFound("CRM document " + kind + " " + number + " does not exist.");
        String n = name == null ? "file" : name.replace('\\', '/');
        String clean = n.substring(n.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._ -]", "_");
        return store.put(kind, number, clean.isBlank() ? "file" : clean, contentType, content, by);
    }

    public List<com.alphaxine.alphavyne.crm.api.CrmFiles.FileRef> filesOf(String kind, String number) { return fileStore().list(kind, number); }
}
