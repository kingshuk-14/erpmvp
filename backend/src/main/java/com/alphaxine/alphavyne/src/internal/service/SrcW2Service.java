package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.RequisitionCreator;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW2;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Wave W2 Sourcing rules: guided requests from the services catalogue (SRC-059) and bid security records (SRC-052). A guided request is checked against the catalogue entry (quantity, value, cost object) and becomes a draft
 * purchase requisition through {@link RequisitionCreator}; above the value limit it is refused with a pointer to a sourcing event. Bid security is a record: it is received, then released or forfeited, and never posts.
 */
@Service
public class SrcW2Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final RequisitionCreator requisitions;
    private final Clock clock;
    private java.util.List<com.alphaxine.alphavyne.src.api.SupplierPayments> payments = java.util.List.of();
    private PortalService portal;
    private com.alphaxine.alphavyne.platform.mail.api.MailApi mail;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMail(com.alphaxine.alphavyne.platform.mail.api.MailApi mail) { this.mail = mail; }
    private java.util.List<com.alphaxine.alphavyne.src.api.SrcFiles> files = java.util.List.of();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setFiles(java.util.List<com.alphaxine.alphavyne.src.api.SrcFiles> files) { this.files = files; }
    private java.util.List<com.alphaxine.alphavyne.src.api.SupplierInvoiceCreator> ivCreators = java.util.List.of();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setIvCreators(java.util.List<com.alphaxine.alphavyne.src.api.SupplierInvoiceCreator> c) { this.ivCreators = c; }
    private java.util.List<com.alphaxine.alphavyne.src.api.OrderChangeApplier> appliers = java.util.List.of();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAppliers(java.util.List<com.alphaxine.alphavyne.src.api.OrderChangeApplier> appliers) { this.appliers = appliers; }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPayments(java.util.List<com.alphaxine.alphavyne.src.api.SupplierPayments> payments) { this.payments = payments; }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPortal(PortalService portal) { this.portal = portal; }

    public SrcW2Service(RecordStores stores, ConfigApi config, RequisitionCreator requisitions, Clock clock) {
        this.stores = stores; this.config = config; this.requisitions = requisitions; this.clock = clock;
    }

    private RecordStore src() { return stores.of("src"); }

    private LocalDate today() { return LocalDate.now(clock); }

    public record GuidedRequest(String service, long qtyMilli, String companyCode, String plant, String currency, String neededBy, String justification, String costObject) {}

    public Map<String, Object> guided(GuidedRequest g, Principal by) {
        if (!config.bool(SrcW2.CFG_GUIDED, null)) throw new PlatformException.Conflict("Guided requests are switched off (configuration " + SrcW2.CFG_GUIDED + ").");
        if (requisitions == null) throw new PlatformException.Conflict("Purchasing is not available to create the requisition.");
        Doc svc = src().find("ref." + SrcB2.R_SVC, String.valueOf(g.service())).filter(r -> "ACTIVE".equals(r.status())).orElseThrow(() -> new PlatformException.Invalid("Service " + g.service() + " is not in the services catalogue."));
        List<String> errors = new ArrayList<>();
        String material = Data.str(svc.data(), "material");
        if (material == null) errors.add("The catalogue entry " + g.service() + " names no service material; ask Purchasing to complete it.");
        if (g.qtyMilli() <= 0) errors.add("The quantity must be more than zero.");
        long maxQty = svc.data().get("maxQty") == null ? 0 : Data.lng(svc.data(), "maxQty");
        if (maxQty > 0 && g.qtyMilli() > maxQty * 1000) errors.add("A guided request may ask for at most " + maxQty + " " + Data.str(svc.data(), "uom") + " of " + Data.str(svc.data(), "name") + ".");
        if (Boolean.TRUE.equals(svc.data().get("requiresCostObject")) && (g.costObject() == null || g.costObject().isBlank())) errors.add(Data.str(svc.data(), "name") + " needs a cost object (a cost centre or project).");
        if (g.justification() == null || g.justification().isBlank()) errors.add("Say why the service is needed.");
        if (g.neededBy() != null && LocalDate.parse(g.neededBy()).isBefore(today())) errors.add("The needed-by date is in the past.");
        long rate = svc.data().get("indicativeRate") == null ? 0 : Data.lng(svc.data(), "indicativeRate");
        long value = Qty.value(g.qtyMilli(), rate);
        long maxValue = svc.data().get("maxValue") == null ? 0 : Data.lng(svc.data(), "maxValue");
        if (maxValue > 0 && value > maxValue) errors.add("The estimated value is above what a guided request may have for this service; start a sourcing event instead.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String note = "Guided request: " + Data.str(svc.data(), "name") + ". " + g.justification() + (Data.str(svc.data(), "contract") == null ? "" : " Contract " + Data.str(svc.data(), "contract") + ".")
                + (Data.str(svc.data(), "approver") == null ? "" : " Approver " + Data.str(svc.data(), "approver") + ".") + (g.costObject() == null ? "" : " Cost object " + g.costObject() + ".");
        String number = requisitions.create(new RequisitionCreator.Request(g.companyCode(), g.plant(), g.currency(), by.username(), note,
                List.of(new RequisitionCreator.Line(material, g.qtyMilli(), Data.str(svc.data(), "uom"), rate > 0 ? rate : null, g.neededBy(), g.costObject()))), by);
        return Data.mapOf("requisition", number, "service", g.service(), "estimatedValue", value, "approver", String.valueOf(Data.str(svc.data(), "approver")));
    }

    // ---- SRC-052 bid security ------------------------------------------------------------------------------------------------------------------------

    public Doc securitySave(Doc d) {
        if (!config.bool(SrcW2.CFG_SECURITY, null)) throw new PlatformException.Conflict("Bid security records are switched off (configuration " + SrcW2.CFG_SECURITY + ").");
        List<String> errors = new ArrayList<>();
        if (Data.lng(d.data(), "amount") <= 0) errors.add("The amount must be more than zero.");
        String kind = Data.str(d.data(), "securityKind");
        if ("PERFORMANCE_GUARANTEE".equals(kind) ? Data.str(d.data(), "contract") == null && Data.str(d.data(), "rfq") == null : Data.str(d.data(), "rfq") == null) errors.add("Name the sourcing event" + ("PERFORMANCE_GUARANTEE".equals(kind) ? " or the contract" : "") + " this security is for.");
        if (("BANK_GUARANTEE".equals(Data.str(d.data(), "instrument"))) && Data.str(d.data(), "validUntil") == null) errors.add("A bank guarantee needs the date it is valid until.");
        String from = Data.str(d.data(), "receivedOn"), to = Data.str(d.data(), "validUntil");
        if (to != null && from != null && LocalDate.parse(to).isBefore(LocalDate.parse(from))) errors.add("The security expires before it was received.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    public Doc securityClose(Doc d, String action, Map<String, Object> p, Principal by) {
        if (!"release".equals(action) && !"forfeit".equals(action) && !"cancel".equals(action)) return d;
        String reason = Data.str(p, "reason") != null ? Data.str(p, "reason") : Data.str(p, "note");
        return d.put("closedOn", today().toString()).put("closedBy", by.username()).put("closeReason", reason);
    }

    /** Securities still held that expire within {@code days} (config src.bidsecurity.warn_days when 0) or already expired, soonest first. */
    public Map<String, Object> securityDue(int days) {
        int window = days > 0 ? days : (int) Math.max(0, config.number(SrcW2.CFG_SECURITY_WARN_DAYS, null));
        LocalDate limit = today().plusDays(window);
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0;
        for (Doc d : src().list(RecordStore.Query.of(SrcW2.SECURITY).status("RECEIVED").limit(100_000))) {
            String to = Data.str(d.data(), "validUntil");
            if (to == null) continue;
            LocalDate v = LocalDate.parse(to);
            if (v.isAfter(limit)) continue;
            long amount = Data.lng(d.data(), "amount");
            total += amount;
            rows.add(Data.mapOf("security", d.number(), "kind", Data.str(d.data(), "securityKind"), "supplier", String.valueOf(d.partnerId()), "event", String.valueOf(Data.str(d.data(), "rfq")), "reference", Data.str(d.data(), "reference"),
                    "currency", d.currency(), "amount", amount, "validUntil", to, "expired", v.isBefore(today()), "daysLeft", java.time.temporal.ChronoUnit.DAYS.between(today(), v)));
        }
        rows.sort(Comparator.comparing(r -> String.valueOf(r.get("validUntil"))));
        return Data.mapOf("asOf", today().toString(), "windowDays", window, "count", rows.size(), "amount", total, "rows", rows);
    }

    // ---- SRC-047 payment status for the supplier -----------------------------------------------------------------------------------------------

    /** The portal supplier's own invoices with status, due date and payment reference. Fails closed: off, or no Finance source, gives an error and never an empty "all paid" list. */
    public Map<String, Object> myPayments(Principal p) {
        if (!config.bool(SrcW2.CFG_PORTAL_PAYMENTS, null)) throw new PlatformException.Conflict("Payment status is not switched on (configuration " + SrcW2.CFG_PORTAL_PAYMENTS + ").");
        var src = payments.stream().filter(com.alphaxine.alphavyne.src.api.SupplierPayments::available).findFirst().orElseThrow(() -> new PlatformException.Conflict("Payment status is not available yet."));
        String vendor = portal.vendorOfLogin(p);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var x : src.forVendor(vendor)) rows.add(Data.mapOf("invoice", x.invoiceRef(), "currency", x.currency(), "amount", x.amount(), "open", x.open(), "status", x.status(), "dueDate", String.valueOf(x.dueDate()), "paidOn", String.valueOf(x.paidOn()), "paymentRef", String.valueOf(x.paymentRef())));
        return Data.mapOf("vendor", vendor, "count", rows.size(), "rows", rows);
    }

    // ---- SRC-044 accepted change proposal updates the order -----------------------------------------------------------------------------------

    /** Accepting a CHANGE_PROPOSED answer sets the promised date on the open order lines (only while src.poack.update_order is on); the document records what was done. Without an applier it fails closed. */
    public Doc ackAccepted(Doc d, Principal by) {
        if (!config.bool(SrcW2.CFG_ACK_UPDATES_PO, null) || !"CHANGE_PROPOSED".equals(Data.str(d.data(), "response")) || Data.str(d.data(), "promisedDate") == null) return d;
        var applier = appliers.stream().findFirst().orElseThrow(() -> new PlatformException.Conflict("Purchasing cannot apply the proposed date to the order here."));
        int n = applier.applyPromisedDate(Data.str(d.data(), "po"), Data.str(d.data(), "promisedDate"), by.username());
        return d.put("orderLinesUpdated", n);
    }

    // ---- SRC-018 registration questionnaire gate ---------------------------------------------------------------------------------------------

    private Doc questionnaireOf(Doc reg) {
        String cat = Data.str(reg.data(), "category");
        if (cat == null) return null;
        String qn = src().find("ref." + SrcDocTypes.CATEGORY, cat).map(c -> Data.str(c.data(), "defaultQuestionnaire")).orElse(null);
        return qn == null ? null : src().find(SrcDocTypes.QNAIRE, qn).filter(q -> "ACTIVE".equals(q.status())).orElse(null);
    }

    /** The questions of the registration's questionnaire with the answer given (blank when none), for the screen and the gate. */
    public Map<String, Object> registrationQuestionnaire(String registration) {
        Doc reg = src().find(SrcDocTypes.SUPPLIER_REG, registration).orElseThrow(() -> new PlatformException.NotFound("Registration " + registration + " not found."));
        Doc q = questionnaireOf(reg);
        List<Map<String, Object>> given = reg.data().get("questionnaireAnswers") instanceof List<?> l ? l.stream().filter(x -> x instanceof Map).map(x -> { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) x; return m; }).toList() : List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        int n = 0;
        if (q != null) for (Map<String, Object> l : Data.lines(q.data())) {
            n++;
            int no = n;
            String a = given.stream().filter(x -> x.get("qNo") != null && Data.lng(x, "qNo") == no).map(x -> Data.str(x, "answer")).findFirst().orElse(null);
            rows.add(Data.mapOf("qNo", n, "section", Data.str(l, "section"), "question", Data.str(l, "question"), "mandatory", Boolean.TRUE.equals(l.get("mandatory")), "answer", a));
        }
        return Data.mapOf("registration", registration, "questionnaire", q == null ? null : q.number(), "rows", rows);
    }

    @org.springframework.transaction.annotation.Transactional
    public Doc answerRegistration(String registration, List<Map<String, Object>> answers, Principal by) {
        Doc reg = src().findForUpdate(SrcDocTypes.SUPPLIER_REG, registration).orElseThrow(() -> new PlatformException.NotFound("Registration " + registration + " not found."));
        if (questionnaireOf(reg) == null) throw new PlatformException.Conflict("This registration has no registration questionnaire (the category names none, or it is not active).");
        List<Map<String, Object>> clean = new ArrayList<>();
        for (Map<String, Object> a : answers == null ? List.<Map<String, Object>>of() : answers) {
            if (a.get("qNo") == null) throw new PlatformException.Invalid("Every answer needs its question number.");
            clean.add(Data.mapOf("qNo", Data.lng(a, "qNo"), "answer", Data.str(a, "answer") == null ? "" : Data.str(a, "answer")));
        }
        Doc out = reg.put("questionnaireAnswers", clean);
        src().update(out);
        return out;
    }

    /** Refuses the approval while a mandatory question of the registration questionnaire is unanswered (only while src.registration.questionnaire_required is on). */
    public void registrationGate(Doc reg) {
        if (!config.bool(SrcW2.CFG_REG_QUESTIONNAIRE, null)) return;
        List<String> blockers = new ArrayList<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) registrationQuestionnaire(reg.number()).get("rows"))
            if (Boolean.TRUE.equals(r.get("mandatory")) && (r.get("answer") == null || String.valueOf(r.get("answer")).isBlank())) blockers.add("Question " + r.get("qNo") + " of the registration questionnaire is not answered: " + r.get("question"));
        if (!blockers.isEmpty()) throw new PlatformException.Invalid(blockers);
    }

    // ---- SRC-046 portal invoice with lines ---------------------------------------------------------------------------------------------------------

    public Doc submitInvoice(Principal p, String po, String invoiceNumber, String invoiceDate, String docKind, String creditFor, String note, List<Map<String, Object>> lines) {
        return portal.invoiceWithLines(p, po, invoiceNumber, invoiceDate, docKind, creditFor, note, lines, config.bool(SrcW2.CFG_INV_LINES, null), config.number(SrcW2.CFG_INV_PRICE_TOL, null));
    }

    /** Accepting an invoice with lines (not a credit memo) creates the draft vendor invoice in Materials when src.portalinv.create_iv is on and no invoice document was named. Fails closed when Materials cannot create it. */
    public Doc invoiceAccepted(Doc d, Map<String, Object> params, Principal by) {
        if (!config.bool(SrcW2.CFG_INV_CREATE_IV, null) || Data.str(params, "ivNumber") != null || "CREDIT_MEMO".equals(Data.str(d.data(), "docKind")) || Data.lines(d.data()).isEmpty()) return d;
        var creator = ivCreators.stream().findFirst().orElseThrow(() -> new PlatformException.Conflict("Materials cannot create the draft invoice here."));
        List<com.alphaxine.alphavyne.src.api.SupplierInvoiceCreator.Line> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) lines.add(new com.alphaxine.alphavyne.src.api.SupplierInvoiceCreator.Line(Data.lng(l, "poLine"), Qty.milli(l, "qty"), Data.lng(l, "unitPrice"), l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount")));
        String iv = creator.createDraft(new com.alphaxine.alphavyne.src.api.SupplierInvoiceCreator.Request(Data.str(d.data(), "po"), Data.str(d.data(), "vendor"), Data.str(d.data(), "invoiceNumber"), Data.str(d.data(), "invoiceDate"), d.currency(), d.amount(), false, lines), by);
        return d.put("ivNumber", iv);
    }

    // ---- SRC-006, SRC-019, SRC-031 files on sourcing documents -----------------------------------------------------------------------------------

    private com.alphaxine.alphavyne.src.api.SrcFiles fileStore() {
        if (!config.bool(SrcW2.CFG_FILES, null)) throw new PlatformException.Conflict("Files on sourcing documents are switched off (configuration " + SrcW2.CFG_FILES + ").");
        return files.stream().filter(com.alphaxine.alphavyne.src.api.SrcFiles::available).findFirst().orElseThrow(() -> new PlatformException.Conflict("File storage is not available yet."));
    }

    /** Stores a file against a sourcing document of the caller's reach. Refused unless a size limit and the accepted content types are configured and the file fits; the name is reduced to its last path segment. */
    public com.alphaxine.alphavyne.src.api.SrcFiles.FileRef attach(String kind, String number, String name, String contentType, byte[] content, Principal by) {
        var store = fileStore();
        long max = config.number(SrcW2.CFG_FILES_MAX, null);
        String types = config.string(SrcW2.CFG_FILES_TYPES, null);
        if (max <= 0 || types == null || types.isBlank()) throw new PlatformException.Conflict("Set the largest file size and the accepted content types (" + SrcW2.CFG_FILES_MAX + ", " + SrcW2.CFG_FILES_TYPES + ") before files are accepted.");
        if (content == null || content.length == 0) throw new PlatformException.Invalid("The file is empty.");
        if (content.length > max) throw new PlatformException.Invalid("The file is larger than the " + max + " bytes allowed.");
        if (contentType == null || java.util.Arrays.stream(types.split(",")).map(String::trim).noneMatch(contentType::equalsIgnoreCase)) throw new PlatformException.Invalid("Files of type " + contentType + " are not accepted.");
        if (src().find(kind, number).isEmpty()) throw new PlatformException.NotFound("Sourcing document " + kind + " " + number + " does not exist.");
        String clean = name == null ? "file" : name.replace('\\', '/').substring(name.replace('\\', '/').lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._ -]", "_");
        return store.put(kind, number, clean.isBlank() ? "file" : clean, contentType, content, by.username());
    }

    public List<com.alphaxine.alphavyne.src.api.SrcFiles.FileRef> filesOf(String kind, String number) { return fileStore().list(kind, number); }

    // ---- SRC-005 invitation by e-mail ------------------------------------------------------------------------------------------------------------

    /** Sends the invitation of a published event to an address and records it on the event. The link is the configured portal address; nothing is sent while the switch or the address is missing. */
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> inviteByEmail(String event, String email, String name, Principal by) {
        if (!config.bool(SrcW2.CFG_INVITE_EMAIL, null)) throw new PlatformException.Conflict("Invitation by e-mail is switched off (configuration " + SrcW2.CFG_INVITE_EMAIL + ").");
        String base = config.string(SrcW2.CFG_PORTAL_URL, null);
        if (base == null || base.isBlank()) throw new PlatformException.Conflict("Set the portal address (" + SrcW2.CFG_PORTAL_URL + ") first.");
        if (mail == null || !mail.enabled()) throw new PlatformException.Conflict("E-mail is not available.");
        if (email == null || !email.matches("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) throw new PlatformException.Invalid("That is not an e-mail address.");
        Doc rfq = src().findForUpdate(SrcDocTypes.RFQ, event).orElseThrow(() -> new PlatformException.NotFound("Event " + event + " not found."));
        if (!"PUBLISHED".equals(rfq.status())) throw new PlatformException.Conflict("Event " + event + " is " + rfq.status() + "; invitations go out for a published event.");
        String body = "Dear " + (name == null || name.isBlank() ? "supplier" : name) + ",\n\nYou are invited to take part in the sourcing event " + event + " - " + Data.str(rfq.data(), "title") + ", open until " + Data.str(rfq.data(), "deadline")
                + ".\nSign in to the supplier portal to see the details and respond: " + base + "\n";
        var r = mail.send(com.alphaxine.alphavyne.platform.mail.api.MailRequest.byPerson(com.alphaxine.alphavyne.platform.mail.api.MailDocTypes.OFFER, List.of(email.toLowerCase()), "Invitation: " + Data.str(rfq.data(), "title"), body, "SRC_RFQ", event, by.username(), null, "src-invite-" + event + "-" + email.toLowerCase()));
        if (com.alphaxine.alphavyne.platform.mail.api.MailResult.FAILED.equals(r.status())) throw new PlatformException.Conflict("The invitation could not be sent: " + r.detail());
        List<Object> sent = new ArrayList<>(rfq.data().get("emailInvites") instanceof List<?> l ? l : List.of());
        sent.add(Data.mapOf("email", email.toLowerCase(), "at", today().toString(), "by", by.username()));
        src().update(rfq.put("emailInvites", sent));
        return Data.mapOf("event", event, "invitations", sent.size());
    }
}
