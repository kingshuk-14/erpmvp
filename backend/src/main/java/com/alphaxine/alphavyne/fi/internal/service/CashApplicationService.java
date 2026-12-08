package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-AR: customer receipts with cash application (clearing against open invoices, partial payments leave a residual), a rule-based matching
 * suggestion, and the dunning proposal (structure and arithmetic only; the notice wording, fees and any statutory content are configuration the customer supplies).
 */
@Service
public class CashApplicationService {
    public static final String SOURCE = "FI_CUSTRECEIPT";
    private final SubledgerService subledger;
    private final PostingApi posting;
    private final RecordStores stores;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final TdsReceivableService tds;

    public CashApplicationService(SubledgerService subledger, PostingApi posting, RecordStores stores, ConfigApi config, OrgDirectory org, TdsReceivableService tds) {
        this.subledger = subledger;
        this.posting = posting;
        this.stores = stores;
        this.config = config;
        this.org = org;
        this.tds = tds;
    }

    // ---- receipts -------------------------------------------------------------------------------------------------------------------------

    Doc receiptBeforeSave(Doc d) {
        String local = org.companyCurrency(d.companyCode()).orElseThrow(() -> new PlatformException.Invalid("Company code " + d.companyCode() + " is not set up in Finance."));
        if (!local.equals(d.currency())) throw new PlatformException.Invalid("Receipts are applied in the company currency " + local + " (foreign-currency clearing needs realised exchange differences, approval A-16).");
        if (Data.lng(d.data(), "amount") <= 0) throw new PlatformException.Invalid("The amount must be greater than zero.");
        return d;
    }

    Doc receiptTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> postReceipt(d, by);
            case "apply" -> apply(d, Data.str(params, "documents"), by);
            case "autoapply" -> autoApply(d, by);
            case "unapply" -> tds.unapply(d, Data.str(params, "reason"), by);
            default -> d;
        };
    }

    private Doc postReceipt(Doc d, Principal by) {
        String customer = Data.str(d.data(), "customer");
        long amount = Data.lng(d.data(), "amount");
        PostingResult r = posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, d.companyCode(), d.docDate(), d.currency(), "fi", SOURCE, d.number(), customer,
                "Customer receipt " + d.number(), Data.str(d.data(), "bankReference"), Map.of(), List.of(new PostingRequest.Item("AMOUNT", amount)), List.of(), by.username()));
        Long item = null;
        for (OpenItem i : subledger.openItems(d.companyCode(), "AR", customer, true)) if (i.entryNumber().equals(r.documentNumber())) item = i.id();
        if (item == null) throw new PlatformException.Conflict("The receipt " + r.documentNumber() + " produced no customer open item; check the CUSTOMER_RECEIPT determination (receivable must be the AR reconciliation account).");
        return d.put("fiDocument", r.documentId()).put("fiNumber", r.documentNumber()).put("receiptItem", item).put("unapplied", amount).put("applications", new ArrayList<>());
    }

    /**
     * Automatic cash application without review, only where it is unambiguous: the policy must be switched on (fi.ar.auto_apply), and one rule-based proposal
     * of high confidence must cover exactly the amount still unapplied. Anything else is refused and left for a person.
     */
    private Doc autoApply(Doc d, Principal by) {
        if (!config.bool(FiConfigKeys.AR_AUTO_APPLY, d.companyCode())) throw new PlatformException.Conflict("Automatic cash application is switched off (Admin Console, Configuration items fi.ar.auto_apply); apply the receipt by hand.");
        long unapplied = d.data().get("unapplied") == null ? 0 : Data.lng(d.data(), "unapplied");
        if (unapplied <= 0) throw new PlatformException.Conflict("Nothing left to apply.");
        long sameAmount = subledger.openItems(d.companyCode(), "AR", Data.str(d.data(), "customer"), true).stream().filter(i -> i.residualTxn() == unapplied).count();
        List<Map<String, Object>> exact = suggest(d.companyCode(), Data.str(d.data(), "customer"), unapplied, Data.str(d.data(), "bankReference")).stream()
                .filter(s -> "high".equals(s.get("confidence")) && Data.lng(s, "covers") == unapplied && !("EXACT_AMOUNT".equals(s.get("rule")) && sameAmount > 1)).toList();
        if (exact.size() != 1 && exact.stream().map(s -> String.valueOf(s.get("documents"))).distinct().count() != 1)
            throw new PlatformException.Invalid(exact.isEmpty() ? "No unambiguous match for " + unapplied + ": a person must apply this receipt." : "More than one candidate fits; a person must choose.");
        @SuppressWarnings("unchecked") List<String> docs = (List<String>) exact.get(0).get("documents");
        return apply(d, String.join(",", docs), by).put("autoApplied", true);
    }

    @SuppressWarnings("unchecked")
    private Doc apply(Doc d, String documents, Principal by) {
        String company = d.companyCode(), customer = Data.str(d.data(), "customer");
        long payItemId = Data.lng(d.data(), "receiptItem");
        List<OpenItem> open = subledger.openItems(company, "AR", customer, true);
        OpenItem pay = open.stream().filter(i -> i.id() == payItemId).findFirst().orElseThrow(() -> new PlatformException.Conflict("Nothing left to apply: the receipt's open item is already cleared."));
        long payResidual = -pay.residualTxn();
        if (payResidual <= 0) throw new PlatformException.Conflict("Nothing left to apply.");
        List<OpenItem> chosen = new ArrayList<>();
        if (documents != null) {
            for (String no : documents.split(",")) {
                String n = no.trim();
                if (n.isEmpty()) continue;
                OpenItem it = open.stream().filter(i -> i.entryNumber().equals(n) && i.id() != payItemId).findFirst()
                        .orElseThrow(() -> new PlatformException.Invalid("FI document " + n + " is not an open customer item of " + customer + "."));
                chosen.add(it);
            }
        } else {
            long sum = 0;
            List<OpenItem> invoices = open.stream().filter(i -> i.residualTxn() > 0).sorted(Comparator.comparing(OpenItem::itemDate).thenComparingLong(OpenItem::id)).toList();
            for (OpenItem i : invoices) { if (sum >= payResidual) break; chosen.add(i); sum += i.residualTxn(); }
        }
        if (chosen.isEmpty()) throw new PlatformException.Invalid("Nothing to apply: customer " + customer + " has no open invoice.");
        List<Long> ids = new ArrayList<>();
        ids.add(payItemId);
        chosen.forEach(i -> ids.add(i.id()));
        // TDS (WP-02): null while fi.tds.enabled is off, and then nothing below differs from the behaviour before the feature existed
        TdsReceivableService.Plan plan = tds.onApply(d, company, customer, chosen, payResidual, by);
        List<Object> before = new ArrayList<>();
        if (plan != null && plan.deducted()) {
            ids.addAll(plan.tdsItemIds());
            for (OpenItem i : subledger.openItems(company, "AR", customer, true)) if (ids.contains(i.id())) before.add(Data.mapOf("item", i.id(), "residualTxn", i.residualTxn(), "residualLocal", i.residualLocal()));
        }
        com.alphaxine.alphavyne.fi.internal.domain.Clearing cleared;
        try { cleared = subledger.clear(company, ids, "Cash application " + d.number() + (plan != null && plan.deducted() ? " with TDS " + plan.entries() : ""), by.username()); }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        long unapplied = subledger.openItems(company, "AR", customer, true).stream().filter(i -> i.id() == payItemId).mapToLong(i -> -i.residualTxn()).sum();
        List<Object> apps = d.data().get("applications") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        Map<String, Object> app = Data.mapOf("documents", chosen.stream().map(OpenItem::entryNumber).toList(), "applied", payResidual - unapplied, "by", by.username());
        if (plan != null && plan.deducted()) {
            app.put("tdsEntries", plan.entries()); app.put("tdsFiDocuments", plan.fiDocuments()); app.put("tdsDeducted", plan.deductedMinor()); app.put("tdsPosition", plan.position());
            app.put("clearingId", cleared.id()); app.put("before", before);
        }
        if (plan != null && plan.exception() != null) app.put("tdsException", plan.exception());
        apps.add(app);
        return d.put("unapplied", unapplied).put("applications", apps);
    }

    /** Rule-based matching proposals for an incoming amount (not a trained model): exact amount, document numbers named in the remittance text, oldest first. */
    public List<Map<String, Object>> suggest(String company, String customer, long amount, String reference) {
        List<OpenItem> inv = subledger.openItems(company, "AR", customer, true).stream().filter(i -> i.residualTxn() > 0).sorted(Comparator.comparing(OpenItem::itemDate).thenComparingLong(OpenItem::id)).toList();
        List<Map<String, Object>> out = new ArrayList<>();
        for (OpenItem i : inv) if (i.residualTxn() == amount) { out.add(Data.mapOf("rule", "EXACT_AMOUNT", "documents", List.of(i.entryNumber()), "covers", amount, "confidence", "high")); break; }
        if (reference != null && !reference.isBlank()) {
            List<OpenItem> named = inv.stream().filter(i -> reference.contains(i.entryNumber())).toList();
            if (!named.isEmpty()) out.add(Data.mapOf("rule", "REFERENCE_MENTIONS_DOCUMENT", "documents", named.stream().map(OpenItem::entryNumber).toList(), "covers", named.stream().mapToLong(OpenItem::residualTxn).sum(), "confidence", "high"));
        }
        List<String> fifo = new ArrayList<>();
        long sum = 0;
        for (OpenItem i : inv) { if (sum >= amount) break; fifo.add(i.entryNumber()); sum += i.residualTxn(); }
        if (!fifo.isEmpty()) out.add(Data.mapOf("rule", "OLDEST_FIRST", "documents", fifo, "covers", Math.min(sum, amount), "confidence", "medium"));
        return out;
    }

    // ---- dunning -----------------------------------------------------------------------------------------------------------------------------

    Doc dunningTransition(Doc d, String action) {
        return switch (action) {
            case "propose" -> propose(d);
            default -> d;
        };
    }

    private Doc propose(Doc d) {
        RecordStore st = stores.of("fi");
        String proc = Data.str(d.data(), "procedure");
        List<Doc> levels = st.list(RecordStore.Query.of("ref." + FiDocTypes.DUNNING_LEVEL).limit(500)).stream()
                .filter(l -> "ACTIVE".equals(l.status()) && proc.equals(Data.str(l.data(), "procedure"))).sorted(Comparator.comparingLong(l -> Data.lng(l.data(), "level"))).toList();
        if (levels.isEmpty()) throw new PlatformException.Invalid("Dunning procedure " + proc + " has no active levels; add them in the Admin Console (Module configuration, Dunning levels).");
        LocalDate run = LocalDate.parse(Data.str(d.data(), "runDate"));
        long terms = config.number(FiConfigKeys.AR_TERMS_DAYS, d.companyCode());
        Map<String, String> customerBlocks = customerBlocks(run), itemBlocks = itemBlocks(run);
        Map<String, List<OpenItem>> byCustomer = new LinkedHashMap<>();
        List<Object> blockedItems = new ArrayList<>();
        for (OpenItem i : subledger.openItems(d.companyCode(), "AR", null, true)) {
            if (i.residualTxn() <= 0 || !i.itemDate().plusDays(terms).isBefore(run)) continue;
            String why = itemBlocks.get(blockKey(i));
            if (why != null && !customerBlocks.containsKey(i.partnerId())) { blockedItems.add(Data.mapOf("customer", i.partnerId(), "document", i.entryNumber(), "amount", i.residualLocal(), "reason", why)); continue; }
            byCustomer.computeIfAbsent(i.partnerId(), k -> new ArrayList<>()).add(i);
        }
        List<Object> notices = new ArrayList<>(), blockedCustomers = new ArrayList<>();
        long total = 0;
        for (Map.Entry<String, List<OpenItem>> e : byCustomer.entrySet()) {
            long days = 0, balance = 0;
            for (OpenItem i : e.getValue()) { days = Math.max(days, java.time.temporal.ChronoUnit.DAYS.between(i.itemDate().plusDays(terms), run)); balance += i.residualLocal(); }
            Doc level = null;
            for (Doc l : levels) if (days >= Data.lng(l.data(), "daysOverdue") && balance >= (l.data().get("minBalance") == null ? 0 : Data.lng(l.data(), "minBalance"))) level = l;
            if (level == null) continue;
            if (customerBlocks.containsKey(e.getKey())) {
                blockedCustomers.add(Data.mapOf("customer", e.getKey(), "level", Data.lng(level.data(), "level"), "daysOverdue", days, "overdueAmount", balance, "items", (long) e.getValue().size(), "reason", customerBlocks.get(e.getKey())));
                continue;
            }
            notices.add(Data.mapOf("customer", e.getKey(), "level", Data.lng(level.data(), "level"), "levelCode", level.number(), "daysOverdue", days, "overdueAmount", balance, "items", (long) e.getValue().size(),
                    "documents", e.getValue().stream().map(OpenItem::entryNumber).toList(), "fee", level.data().get("fee") == null ? 0L : Data.lng(level.data(), "fee"), "noticeText", Data.str(level.data(), "noticeText") == null ? "" : Data.str(level.data(), "noticeText")));
            total += balance;
        }
        return d.put("notices", notices).put("blockedCustomers", blockedCustomers).put("blockedItems", blockedItems).put("termsDays", terms).withAmount(total);
    }

    // ---- dunning blocks (FI-003) --------------------------------------------------------------------------------------------------------------

    /** Reference codes cannot hold '/', so the accounting document number JV/26-27/000002 is blocked as JV-26-27-000002. */
    public static String blockKey(OpenItem i) { return i.entryNumber().replace('/', '-'); }

    /** Customers whose dunning is blocked on the given date (active record, and blockedUntil empty or not before that date): customer number to reason. */
    public Map<String, String> customerBlocks(LocalDate on) { return activeBlocks(FiDocTypes.DUNNING_BLOCK, on); }

    /** Customer invoices whose dunning is blocked on the given date: blockKey to reason. */
    public Map<String, String> itemBlocks(LocalDate on) { return activeBlocks(FiDocTypes.DUNNING_ITEM_BLOCK, on); }

    private Map<String, String> activeBlocks(String kind, LocalDate on) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Doc b : stores.of("fi").list(RecordStore.Query.of("ref." + kind).limit(5000))) {
            if (!"ACTIVE".equals(b.status())) continue;
            String until = Data.str(b.data(), "blockedUntil");
            if (until != null && !until.isBlank() && LocalDate.parse(until).isBefore(on)) continue;
            out.put(b.number(), Data.str(b.data(), "reason") == null ? "dunning block" : Data.str(b.data(), "reason"));
        }
        return out;
    }
}
