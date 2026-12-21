package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.ReceivablesApi;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.iam.api.LimitedAccounts;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.CustomerCases;
import com.alphaxine.alphavyne.sd.api.PortalFieldMatrix;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The customer portal (SD-009, CRM-007). Every call starts from the signed-in login: its portal account names the one customer it belongs to, every row returned is that
 * customer's, and a document of another customer is reported as not found (not as forbidden, so existence is not revealed). The customer is never taken from a request.
 * Responses are built field by field from an allow-list: credit exposure, availability sources, costs, list prices and pricing steps, margins and internal notes are never part of a response.
 */
@Service
public class CustomerPortalService {
    /** Orders the customer may see: confirmed ones and later (a draft is still the seller's work in progress). */
    private static final Set<String> VISIBLE_ORDER = Set.of("OPEN", "PARTIALLY_DELIVERED", "DELIVERED", "CLOSED", "CANCELLED");
    private final RecordStores stores;
    private final CustomerPortalAccounts accounts;
    private final BillingService billing;
    private final ReceivablesApi receivables;
    private final OrgDirectory org;
    private final List<CustomerCases> cases;
    private final PortalAccess access;
    private final LimitedAccounts logins;
    private final AuditLog audit;

    public CustomerPortalService(RecordStores stores, CustomerPortalAccounts accounts, BillingService billing, ReceivablesApi receivables, OrgDirectory org, List<CustomerCases> cases,
                                 PortalAccess access, LimitedAccounts logins, AuditLog audit) {
        this.access = access;
        this.logins = logins;
        this.audit = audit;
        this.stores = stores;
        this.accounts = accounts;
        this.billing = billing;
        this.receivables = receivables;
        this.org = org;
        this.cases = cases;
    }

    private RecordStore store() { return stores.of("sd"); }

    /** Who the login is: its active account and the customer it may see. */
    public record Who(String username, String account, String customer, String displayName) {}

    /** The login's active account, for any call. Flag off: 404. Customer not on the allow-list: 403. */
    private Who identify(Principal p) {
        access.requireEnabled();
        Doc a = accounts.activeFor(p.username());
        if (a == null) throw new PlatformException.Forbidden("This login is not linked to an active customer portal account.");
        access.requireAllowed(a.partnerId());
        return new Who(p.username(), a.number(), a.partnerId(), Data.str(a.data(), "displayName"));
    }

    /** As {@link #identify} and the one-time password handed over by Sales must have been replaced: until then no data is served. */
    public Who who(Principal p) {
        Who w = identify(p);
        if (!logins.initialPasswordReplaced(p.username())) throw new PlatformException.Forbidden("Change the one-time password you were given before using the portal.");
        return w;
    }

    private void read(Who w, String type, String id, String detail) {
        audit.record(AuditEvent.of(w.username(), "sd", "PORTAL_READ", type, id).withDetail("account " + w.account() + ", customer " + w.customer() + (detail == null ? "" : ", " + detail)));
    }

    private void readList(Who w, String type, List<String> ids) {
        String joined = String.join(",", ids);
        read(w, type, null, ids.size() + " documents: " + (joined.length() > 800 ? joined.substring(0, 800) + ",..." : joined));
    }

    public Map<String, Object> me(Principal p) {
        Who w = identify(p);
        return PortalFieldMatrix.project(PortalFieldMatrix.ME, Data.mapOf("username", w.username(), "displayName", w.displayName(), "customer", w.customer(), "account", w.account(),
                "passwordChangeRequired", !logins.initialPasswordReplaced(p.username())));
    }

    // ---- orders and delivery tracking ---------------------------------------------------------------------------------------------------------
    // Every response is built from the document's own data plus derived values and then passed through PortalFieldMatrix: a field that is not in the matrix is dropped.

    private Doc ownOrder(Who w, String number) {
        Doc o = store().find(SdDocTypes.ORDER, number).orElse(null);
        if (o == null || !w.customer().equals(o.partnerId()) || !VISIBLE_ORDER.contains(o.status())) throw new PlatformException.NotFound("Order " + number + " not found.");
        return o;
    }

    private static Map<String, Object> orderSource(Doc o) {
        long ordered = 0, delivered = 0, billed = 0;
        for (Map<String, Object> l : Data.lines(o.data())) { ordered += Data.lng(l, "qtyMilli"); delivered += Data.lng(l, "deliveredMilli"); billed += Data.lng(l, "billedMilli"); }
        Map<String, Object> src = new LinkedHashMap<>(o.data());
        src.putAll(Data.mapOf("number", o.number(), "status", o.status(), "orderDate", Data.str(o.data(), "docDate"), "requestedDate", Data.str(o.data(), "requestedDate"), "customerPO", Data.str(o.data(), "customerPO"),
                "amount", o.amount(), "currency", o.currency(), "orderedMilli", ordered, "deliveredMilli", delivered, "billedMilli", billed, "contract", Data.str(o.data(), "contract")));
        return src;
    }

    public List<Map<String, Object>> orders(Principal p) {
        Who w = who(p);
        List<Doc> docs = new ArrayList<>();
        for (Doc o : store().list(RecordStore.Query.of(SdDocTypes.ORDER).partner(w.customer()).limit(10_000))) if (VISIBLE_ORDER.contains(o.status())) docs.add(o);
        docs.sort(Comparator.comparing(Doc::createdAt).reversed());
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (Doc o : docs) { out.add(PortalFieldMatrix.project(PortalFieldMatrix.ORDER, orderSource(o))); ids.add(o.number()); }
        readList(w, "SD_" + SdDocTypes.ORDER, ids);
        return out;
    }

    private static String shipStatus(Doc d) { return "POSTED".equals(d.status()) ? "SHIPPED" : "BEING_PICKED"; }

    public Map<String, Object> orderDetail(Principal p, String number) {
        Who w = who(p);
        Doc o = ownOrder(w, number);
        Map<String, Object> out = orderSource(o);
        List<Object> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(o.data())) {
            Map<String, Object> src = new LinkedHashMap<>(l);
            src.putAll(Data.mapOf("lineNo", Data.lng(l, "lineNo"), "material", Data.str(l, "material"), "uom", Data.str(l, "uom"), "qtyMilli", Data.lng(l, "qtyMilli"), "unitPrice", Data.lng(l, "unitPrice"),
                    "amount", Data.lng(l, "netAmount"), "deliveredMilli", Data.lng(l, "deliveredMilli"), "billedMilli", Data.lng(l, "billedMilli"), "promisedDate", Data.str(l, "atpDate")));
            lines.add(src);
        }
        out.put("lines", lines);
        List<Object> deliveries = new ArrayList<>();
        Set<String> dlNumbers = new LinkedHashSet<>();
        for (Doc d : store().list(RecordStore.Query.of(SdDocTypes.DELIVERY).data("salesOrder", number).limit(10_000))) {
            if (!List.of("PICKING", "POSTED").contains(d.status())) continue;   // a draft or cancelled delivery is internal
            dlNumbers.add(d.number());
            List<Object> dl = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(d.data())) {
                Map<String, Object> src = new LinkedHashMap<>(l);
                src.putAll(Data.mapOf("orderLine", Data.lng(l, "soLine"), "material", Data.str(l, "material"), "qtyMilli", Data.lng(l, "qtyMilli")));
                dl.add(src);
            }
            Map<String, Object> src = new LinkedHashMap<>(d.data());
            src.putAll(Data.mapOf("number", d.number(), "status", shipStatus(d), "shippedOn", "POSTED".equals(d.status()) ? d.docDate() == null ? null : d.docDate().toString() : null, "carrier", Data.str(d.data(), "carrier"),
                    "trackingRef", Data.str(d.data(), "trackingRef"), "expectedArrival", Data.str(d.data(), "expectedArrival"), "lines", dl));
            deliveries.add(src);
        }
        out.put("deliveries", deliveries);
        List<Object> invoices = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(SdDocTypes.BILLING).partner(w.customer()).limit(10_000))) {
            if (!"POSTED".equals(b.status()) || !dlNumbers.contains(Data.str(b.data(), "delivery"))) continue;
            invoices.add(invoiceSource(b));
            seen.add(b.number());
        }
        out.put("invoices", invoices);
        read(w, "SD_" + SdDocTypes.ORDER, number, "deliveries " + String.join(",", dlNumbers) + "; invoices " + String.join(",", seen));
        return PortalFieldMatrix.project(PortalFieldMatrix.ORDER_DETAIL, out);
    }

    private Map<String, Object> invoiceSource(Doc b) {
        Map<String, Object> ps = billing.paymentStatus(b);
        Map<String, Object> src = new LinkedHashMap<>(b.data());
        src.putAll(Data.mapOf("number", b.number(), "date", b.docDate() == null ? Data.str(b.data(), "docDate") : b.docDate().toString(), "amount", b.amount(), "currency", b.currency(), "paymentStatus", ps.get("status"), "open", ps.get("open")));
        return src;
    }

    // ---- account status -------------------------------------------------------------------------------------------------------------------

    /** Open balance per company code and the customer's posted invoices with their payment status. Credit limit and exposure are internal and not shown. */
    public Map<String, Object> account(Principal p) {
        Who w = who(p);
        Set<String> companies = new LinkedHashSet<>();
        List<Object> invoices = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(SdDocTypes.BILLING).partner(w.customer()).limit(10_000))) {
            if (!"POSTED".equals(b.status())) continue;
            companies.add(b.companyCode());
            invoices.add(invoiceSource(b));
            ids.add(b.number());
        }
        for (Doc o : store().list(RecordStore.Query.of(SdDocTypes.ORDER).partner(w.customer()).limit(10_000))) companies.add(o.companyCode());
        List<Object> balances = new ArrayList<>();
        for (String c : companies) balances.add(Data.mapOf("companyCode", c, "currency", org.companyCurrency(c).orElse(null), "openBalance", receivables.openBalanceLocal(c, w.customer())));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customer", w.customer()); out.put("balances", balances); out.put("invoices", invoices);
        readList(w, "SD_" + SdDocTypes.BILLING, ids);
        return PortalFieldMatrix.project(PortalFieldMatrix.ACCOUNT, out);
    }

    // ---- tickets --------------------------------------------------------------------------------------------------------------------------

    private CustomerCases cases() {
        if (cases.isEmpty()) throw new PlatformException.Conflict("Service tickets are not available in this installation.");
        return cases.get(0);
    }

    public List<Map<String, Object>> tickets(Principal p) {
        Who w = who(p);
        List<Map<String, Object>> out = PortalFieldMatrix.projectAll(PortalFieldMatrix.TICKET, cases().tickets(w.customer()));
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> t : out) ids.add(String.valueOf(t.get("number")));
        readList(w, "CRM_TICKET", ids);
        return out;
    }

    public Map<String, Object> ticket(Principal p, String number) {
        Who w = who(p);
        Map<String, Object> t = cases().ticket(w.customer(), number);
        read(w, "CRM_TICKET", number, null);
        return PortalFieldMatrix.project(PortalFieldMatrix.TICKET_DETAIL, t);
    }

    public Map<String, Object> raiseTicket(Principal p, String subject, String description, String priority) {
        Who w = who(p);
        return PortalFieldMatrix.project(PortalFieldMatrix.TICKET_DETAIL, cases().open(w.customer(), p.username(), subject, description, priority));
    }

    public Map<String, Object> replyTicket(Principal p, String number, String text) {
        Who w = who(p);
        return PortalFieldMatrix.project(PortalFieldMatrix.TICKET_DETAIL, cases().reply(w.customer(), number, p.username(), text));
    }
}
