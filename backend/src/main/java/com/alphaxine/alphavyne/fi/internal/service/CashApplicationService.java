package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.platform.config.api.FxConfig;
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
import java.util.Optional;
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
    private final FxConverter fx;

    private final PaymentTermsService termsService;   // null: due dates are the item date plus the company-wide days

    public CashApplicationService(SubledgerService subledger, PostingApi posting, RecordStores stores, ConfigApi config, OrgDirectory org, TdsReceivableService tds, FxConverter fx) { this(subledger, posting, stores, config, org, tds, fx, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public CashApplicationService(SubledgerService subledger, PostingApi posting, RecordStores stores, ConfigApi config, OrgDirectory org, TdsReceivableService tds, FxConverter fx, PaymentTermsService termsService) {
        this.termsService = termsService;
        this.fx = fx;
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
        boolean foreign = !local.equals(d.currency());
        if (foreign && !config.bool(FxConfig.SD_FX_ENABLED, d.companyCode())) throw new PlatformException.Invalid("Receipts are applied in the company currency " + local + " (foreign-currency clearing needs realised exchange differences, approval A-16).");
        if (Data.lng(d.data(), "amount") <= 0) throw new PlatformException.Invalid("The amount must be greater than zero.");
        if (!foreign) {
            if (Data.str(d.data(), "rate") != null) throw new PlatformException.Invalid("An exchange rate only applies to a receipt in a foreign currency.");
            return d;
        }
        // foreign currency (WP-06): the receipt is posted at the rate of its date, keyed by the user (RBI reference rate, type M) or taken from the rate table; the invoice keeps its own rate
        java.math.BigDecimal rate;
        String typed = Data.str(d.data(), "rate");
        try {
            if (typed != null) {
                rate = new java.math.BigDecimal(typed.trim());
                if (rate.signum() <= 0 || rate.stripTrailingZeros().scale() > 10) throw new NumberFormatException();
            } else rate = fx.rate(d.currency(), local, d.docDate());
        } catch (NumberFormatException e) { throw new PlatformException.Invalid("The exchange rate '" + typed + "' must be a positive number with at most 10 decimals."); }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        return d.put("docRate", rate.stripTrailingZeros().toPlainString()).put("rateType", "M").put("rateSource", typed != null ? "ENTERED" : "MASTER_DATA");
    }

    Doc receiptTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> postReceipt(d, by);
            case "apply" -> apply(d, Data.str(params, "documents"), by);
            case "autoapply" -> autoApply(d, by);
            case "apply_difference" -> applyDifference(d, Data.str(params, "documents"), Data.str(params, "reason"), by);
            case "unapply" -> tds.unapply(d, Data.str(params, "reason"), by);
            default -> d;
        };
    }

    /**
     * FI-081: the invoices chosen exceed the money by a small amount. With fi.ar.payment_differences on and the amount within the limit of the reason, the difference is written off (or booked as a
     * bank charge) through PostingApi as a customer credit item, and the invoices, the receipt and that item are cleared together. A larger difference, or no limit set, is refused.
     */
    private Doc applyDifference(Doc d, String documents, String reason, Principal by) {
        String company = d.companyCode(), customer = Data.str(d.data(), "customer");
        if (!config.bool(com.alphaxine.alphavyne.fi.api.FiW2.CFG_PAYMENT_DIFFERENCES, company)) throw new PlatformException.Conflict("Payment differences are switched off (fi.ar.payment_differences); apply the receipt normally and leave the difference open.");
        boolean charge = "BANK_CHARGE".equals(reason);
        if (!charge && !"SMALL_DIFFERENCE".equals(reason)) throw new PlatformException.Invalid("The reason is SMALL_DIFFERENCE or BANK_CHARGE.");
        if (!d.currency().equals(org.companyCurrency(company).orElse(d.currency()))) throw new PlatformException.Invalid("A difference on a receipt in a foreign currency is not supported.");
        long payItemId = Data.lng(d.data(), "receiptItem");
        List<OpenItem> open = subledger.openItems(company, "AR", customer, true);
        OpenItem pay = open.stream().filter(i -> i.id() == payItemId).findFirst().orElseThrow(() -> new PlatformException.Conflict("Nothing left to apply: the receipt's open item is already cleared."));
        long payResidual = -pay.residualTxn();
        List<OpenItem> chosen = new ArrayList<>();
        for (String no : documents.split(",")) {
            String n = no.trim();
            if (n.isEmpty()) continue;
            OpenItem it = open.stream().filter(i -> i.entryNumber().equals(n) && i.id() != payItemId).findFirst().orElseThrow(() -> new PlatformException.Invalid("FI document " + n + " is not an open customer item of " + customer + "."));
            if (it.residualTxn() <= 0 || !it.currency().equals(pay.currency())) throw new PlatformException.Invalid("FI document " + n + " is not an open invoice in " + pay.currency() + ".");
            chosen.add(it);
        }
        if (chosen.isEmpty()) throw new PlatformException.Invalid("Name the invoices the customer paid.");
        long diff = chosen.stream().mapToLong(OpenItem::residualTxn).sum() - payResidual;
        if (diff <= 0) throw new PlatformException.Invalid("The receipt covers the invoices; there is no difference to write off. Apply it normally.");
        long limit = config.number(charge ? com.alphaxine.alphavyne.fi.api.FiW2.CFG_BANK_CHARGE_MAX : com.alphaxine.alphavyne.fi.api.FiW2.CFG_DIFFERENCE_TOLERANCE, company);
        if (limit <= 0) throw new PlatformException.Invalid("No limit is set for this reason (" + (charge ? com.alphaxine.alphavyne.fi.api.FiW2.CFG_BANK_CHARGE_MAX : com.alphaxine.alphavyne.fi.api.FiW2.CFG_DIFFERENCE_TOLERANCE) + " is 0); the difference " + diff + " stays open.");
        if (diff > limit) throw new PlatformException.Invalid("The difference " + diff + " is more than the limit " + limit + " (minor units); it stays open.");
        List<Object> apps = d.data().get("applications") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        PostingResult pr = posting.post(new PostingRequest(charge ? BusinessEvents.BANK_CHARGE_DEDUCTION : BusinessEvents.PAYMENT_DIFFERENCE_WRITEOFF, company, d.docDate(), d.currency(), "fi", SOURCE + "_DIFF", d.number() + "/D" + (apps.size() + 1), customer,
                (charge ? "Bank charge deducted by the payer, receipt " : "Small difference written off, receipt ") + d.number(), d.number(), Map.of(), List.of(new PostingRequest.Item("AMOUNT", diff)), List.of(), by.username()));
        Long diffItem = null;
        for (OpenItem oi : subledger.openItems(company, "AR", customer, true)) if (oi.entryNumber().equals(pr.documentNumber()) && oi.residualTxn() < 0) diffItem = oi.id();
        if (diffItem == null) throw new PlatformException.Conflict("The difference posting " + pr.documentNumber() + " produced no customer open item; check the determination (AR_RECON must be the receivable account).");
        List<Long> ids = new ArrayList<>(List.of(payItemId, diffItem));
        chosen.forEach(i -> ids.add(i.id()));
        try { subledger.clear(company, ids, "Cash application " + d.number() + " with " + reason + " " + pr.documentNumber(), by.username(), false); }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        long unapplied = subledger.openItems(company, "AR", customer, true).stream().filter(i -> i.id() == payItemId).mapToLong(i -> -i.residualTxn()).sum();
        apps.add(Data.mapOf("documents", chosen.stream().map(OpenItem::entryNumber).toList(), "applied", payResidual - unapplied, "difference", diff, "differenceReason", reason, "differenceFiDocument", pr.documentNumber(), "by", by.username()));
        return d.put("unapplied", unapplied).put("applications", apps);
    }

    private Doc postReceipt(Doc d, Principal by) {
        String customer = Data.str(d.data(), "customer");
        long amount = Data.lng(d.data(), "amount");
        PostingResult r = posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, d.companyCode(), d.docDate(), d.currency(), "fi", SOURCE, d.number(), customer,
                "Customer receipt " + d.number(), Data.str(d.data(), "bankReference"), Map.of(), List.of(new PostingRequest.Item("AMOUNT", amount)), List.of(), by.username(),
                Data.str(d.data(), "docRate") == null ? null : new java.math.BigDecimal(Data.str(d.data(), "docRate"))));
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
            List<OpenItem> invoices = open.stream().filter(i -> i.residualTxn() > 0 && i.currency().equals(pay.currency())).sorted(   // only invoices in the receipt's currency can be cleared against it
                    Comparator.comparing(OpenItem::itemDate).thenComparingLong(OpenItem::id)).toList();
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
        boolean foreignReceipt = !d.currency().equals(org.companyCurrency(company).orElse(d.currency()));
        if (foreignReceipt && plan != null) throw new PlatformException.Invalid("TDS on a receipt in a foreign currency is not supported.");
        List<SubledgerService.Realised> realised = List.of();
        try {
            var res = subledger.clear(company, ids, "Cash application " + d.number() + (plan != null && plan.deducted() ? " with TDS " + plan.entries() : ""), by.username(), foreignReceipt);
            cleared = res.clearing(); realised = res.realised();
        }
        catch (com.alphaxine.alphavyne.fi.internal.domain.LedgerException e) { throw new PlatformException.Invalid(e.getMessage()); }
        long unapplied = subledger.openItems(company, "AR", customer, true).stream().filter(i -> i.id() == payItemId).mapToLong(i -> -i.residualTxn()).sum();
        List<Object> apps = d.data().get("applications") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        Map<String, Object> app = Data.mapOf("documents", chosen.stream().map(OpenItem::entryNumber).toList(), "applied", payResidual - unapplied, "by", by.username());
        if (plan != null && plan.deducted()) {
            app.put("tdsEntries", plan.entries()); app.put("tdsFiDocuments", plan.fiDocuments()); app.put("tdsDeducted", plan.deductedMinor()); app.put("tdsPosition", plan.position());
            app.put("clearingId", cleared.id()); app.put("before", before);
        }
        if (!realised.isEmpty()) app.put("realisedFx", realised.stream().map(r -> Data.mapOf("document", r.entryNumber(), "clearedTxn", r.clearedTxn(), "bookedLocal", r.bookedLocal(), "settledLocal", r.settledLocal(), "gainLoss", r.gainLoss())).toList());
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
        long tol = config.number(FiW1.CFG_CASH_TOLERANCE, company);   // FI-080: an invoice a little off the amount (bank charge deducted by the payer); a proposal only, never applied automatically
        if (tol > 0) for (OpenItem i : inv) if (i.residualTxn() != amount && Math.abs(i.residualTxn() - amount) <= tol) { out.add(Data.mapOf("rule", "WITHIN_TOLERANCE", "documents", List.of(i.entryNumber()), "covers", Math.min(i.residualTxn(), amount), "confidence", "medium", "difference", i.residualTxn() - amount)); break; }
        List<String> allowed = config.stringList(FiW1.CFG_CASH_RULES, company);   // FI-080: the rules the company wants proposals from; blank = all of them, as before
        if (!allowed.isEmpty()) out.removeIf(x -> !allowed.contains(String.valueOf(x.get("rule"))));
        return out;
    }

    // ---- dunning -----------------------------------------------------------------------------------------------------------------------------

    Doc dunningTransition(Doc d, String action) {
        return switch (action) {
            case "propose" -> propose(d);
            case "issue" -> issue(d);
            default -> d;
        };
    }

    /** The due date of an open customer item under the company's payment terms (the terms master when on, else fi.ar.payment_terms_days from the item date). */
    public LocalDate dueDate(String company, OpenItem i) { return dueOf(company, i, config.number(FiConfigKeys.AR_TERMS_DAYS, company)); }

    private LocalDate dueOf(String company, OpenItem i, long terms) { return termsService == null ? i.itemDate().plusDays(terms) : termsService.due(company, "CUSTOMER", i, terms); }

    private List<Doc> levelsOf(String proc) {
        return stores.of("fi").list(RecordStore.Query.of("ref." + FiDocTypes.DUNNING_LEVEL).limit(500)).stream()
                .filter(l -> "ACTIVE".equals(l.status()) && proc.equals(Data.str(l.data(), "procedure"))).sorted(Comparator.comparingLong(l -> Data.lng(l.data(), "level"))).toList();
    }

    /** The dunning level state of a customer invoice (FI-082): the highest level issued so far and when. Internal record, written when a run is issued. */
    private static String stateKey(String company, OpenItem i) { return company + "|" + blockKey(i); }

    private Optional<Doc> state(String company, OpenItem i) { return stores.of("fi").find(FiA1.DUNNING_STATE, stateKey(company, i)); }

    private Doc propose(Doc d) {
        RecordStore st = stores.of("fi");
        String company = d.companyCode(), proc = Data.str(d.data(), "procedure");
        List<Doc> runLevels = levelsOf(proc);
        if (runLevels.isEmpty()) throw new PlatformException.Invalid("Dunning procedure " + proc + " has no active levels; add them in the Admin Console (Module configuration, Dunning levels).");
        boolean perCustomer = config.bool(FiA1.CFG_DUNNING_CUSTOMER_PROC, company), carry = config.bool(FiA1.CFG_DUNNING_CARRY, company), interest = config.bool(FiA1.CFG_DUNNING_INTEREST, company);
        long dayBasis = Math.max(1, config.number(FiA1.CFG_DUNNING_DAY_BASIS, company));
        LocalDate run = LocalDate.parse(Data.str(d.data(), "runDate"));
        long terms = config.number(FiConfigKeys.AR_TERMS_DAYS, company);
        Map<String, String> customerBlocks = customerBlocks(run), itemBlocks = itemBlocks(run);
        Map<String, List<OpenItem>> byCustomer = new LinkedHashMap<>();
        List<Object> blockedItems = new ArrayList<>();
        for (OpenItem i : subledger.openItems(company, "AR", null, true)) {
            if (i.residualTxn() <= 0 || !dueOf(company, i, terms).isBefore(run)) continue;
            String why = itemBlocks.get(blockKey(i));
            if (why != null && !customerBlocks.containsKey(i.partnerId())) { blockedItems.add(Data.mapOf("customer", i.partnerId(), "document", i.entryNumber(), "amount", i.residualLocal(), "reason", why)); continue; }
            byCustomer.computeIfAbsent(i.partnerId(), k -> new ArrayList<>()).add(i);
        }
        List<Object> notices = new ArrayList<>(), blockedCustomers = new ArrayList<>(), held = new ArrayList<>();
        long total = 0;
        for (Map.Entry<String, List<OpenItem>> e : byCustomer.entrySet()) {
            String procedure = proc;
            if (perCustomer) {
                String own = st.find("ref." + FiA1.CUSTOMER_FI, e.getKey().toUpperCase(java.util.Locale.ROOT)).filter(x -> "ACTIVE".equals(x.status())).map(x -> Data.str(x.data(), "dunningProcedure")).orElse(null);
                if (own != null) procedure = own;
            }
            List<Doc> levels = procedure.equals(proc) ? runLevels : levelsOf(procedure);
            if (levels.isEmpty()) { held.add(Data.mapOf("customer", e.getKey(), "reason", "the customer's dunning procedure " + procedure + " has no active levels")); continue; }
            long days = 0, balance = 0;
            for (OpenItem i : e.getValue()) { days = Math.max(days, java.time.temporal.ChronoUnit.DAYS.between(dueOf(company, i, terms), run)); balance += i.residualLocal(); }
            Doc level = null;
            for (Doc l : levels) if (days >= Data.lng(l.data(), "daysOverdue") && balance >= (l.data().get("minBalance") == null ? 0 : Data.lng(l.data(), "minBalance"))) level = l;
            if (level == null) continue;
            long previous = 0;
            LocalDate previousDate = null;
            if (carry) {
                for (OpenItem i : e.getValue()) {
                    Optional<Doc> s = state(company, i);
                    if (s.isPresent() && Data.lng(s.get().data(), "lastLevel") >= previous) { previous = Data.lng(s.get().data(), "lastLevel"); previousDate = LocalDate.parse(Data.str(s.get().data(), "lastDate")); }
                }
                long target = Data.lng(level.data(), "level");
                if (target <= previous) { held.add(Data.mapOf("customer", e.getKey(), "level", target, "reason", "already notified at level " + previous + (previousDate == null ? "" : " on " + previousDate))); continue; }
                long wait = level.data().get("minDaysSincePrevious") == null ? 0 : Data.lng(level.data(), "minDaysSincePrevious");
                if (previousDate != null && java.time.temporal.ChronoUnit.DAYS.between(previousDate, run) < wait) { held.add(Data.mapOf("customer", e.getKey(), "level", target, "reason", "level " + target + " may follow level " + previous + " after " + wait + " days (since " + previousDate + ")")); continue; }
            }
            if (customerBlocks.containsKey(e.getKey())) {
                blockedCustomers.add(Data.mapOf("customer", e.getKey(), "level", Data.lng(level.data(), "level"), "daysOverdue", days, "overdueAmount", balance, "items", (long) e.getValue().size(), "reason", customerBlocks.get(e.getKey())));
                continue;
            }
            long interestAmount = 0;
            long bp = level.data().get("interestBp") == null ? 0 : Data.lng(level.data(), "interestBp");
            if (interest && bp > 0) for (OpenItem i : e.getValue())
                interestAmount += java.math.BigDecimal.valueOf(i.residualLocal()).multiply(java.math.BigDecimal.valueOf(bp)).multiply(java.math.BigDecimal.valueOf(Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(dueOf(company, i, terms), run))))
                        .divide(java.math.BigDecimal.valueOf(10_000L * dayBasis), 0, java.math.RoundingMode.HALF_UP).longValueExact();
            Map<String, Object> n = Data.mapOf("customer", e.getKey(), "level", Data.lng(level.data(), "level"), "levelCode", level.number(), "procedure", procedure, "daysOverdue", days, "overdueAmount", balance, "items", (long) e.getValue().size(),
                    "documents", e.getValue().stream().map(OpenItem::entryNumber).toList(), "fee", level.data().get("fee") == null ? 0L : Data.lng(level.data(), "fee"), "noticeText", Data.str(level.data(), "noticeText") == null ? "" : Data.str(level.data(), "noticeText"));
            if (carry) n.put("previousLevel", previous);
            if (interest) { n.put("interest", interestAmount); n.put("interestNote", "Computed on the overdue balance per item (simple, " + bp + " basis points a year, day basis " + dayBasis + "); recorded on the notice only, not posted."); }
            notices.add(n);
            total += balance;
        }
        return d.put("notices", notices).put("blockedCustomers", blockedCustomers).put("blockedItems", blockedItems).put("held", held).put("termsDays", terms).withAmount(total);
    }

    /** Issue: remember the level each notified invoice reached, so the next run carries on from there (FI-082). Nothing is posted: fees and interest stay on the notice. */
    private Doc issue(Doc d) {
        RecordStore st = stores.of("fi");
        Object o = d.data().get("notices");
        if (!(o instanceof List<?> list)) return d;
        String company = d.companyCode();
        LocalDate run = LocalDate.parse(Data.str(d.data(), "runDate"));
        java.time.Instant at = java.time.Instant.now(java.time.Clock.systemUTC()).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        for (Object x : list) {
            @SuppressWarnings("unchecked") Map<String, Object> n = (Map<String, Object>) x;
            for (Object doc : (List<?>) n.get("documents")) {
                String key = company + "|" + String.valueOf(doc).replace('/', '-');
                Map<String, Object> data = Data.mapOf("customer", Data.str(n, "customer"), "document", String.valueOf(doc), "lastLevel", Data.lng(n, "level"), "lastDate", run.toString(), "run", d.number());
                Optional<Doc> cur = st.findForUpdate(FiA1.DUNNING_STATE, key);
                if (cur.isPresent()) {
                    if (Data.lng(cur.get().data(), "lastLevel") > Data.lng(n, "level")) continue;
                    Doc c = cur.get();
                    st.update(new Doc(c.id(), c.kind(), c.number(), c.companyCode(), c.status(), c.partnerId(), c.docDate(), c.currency(), c.amount(), data, c.createdBy(), c.createdAt(), "system", at, c.version()));
                } else st.insert(new Doc(0, FiA1.DUNNING_STATE, key, company, "ACTIVE", null, run, null, 0, data, "system", at, "system", at, 0));
            }
        }
        return d;
    }

    /** The printable notice of one customer of a run (FI-082): the level's wording you supplied, the open invoices, fee and interest as recorded. Plain text and structured lines; nothing statutory ships. */
    public Map<String, Object> notice(Doc run, String customer) {
        Object o = run.data().get("notices");
        if (o instanceof List<?> list) for (Object x : list) {
            @SuppressWarnings("unchecked") Map<String, Object> n = (Map<String, Object>) x;
            if (!customer.equals(Data.str(n, "customer"))) continue;
            List<Map<String, Object>> lines = new ArrayList<>();
            for (OpenItem i : subledger.openItems(run.companyCode(), "AR", customer, true)) if (((List<?>) n.get("documents")).contains(i.entryNumber()))
                lines.add(Data.mapOf("document", i.entryNumber(), "itemDate", i.itemDate().toString(), "currency", i.currency(), "open", i.residualTxn()));
            StringBuilder t = new StringBuilder();
            t.append("Dunning notice, level ").append(Data.lng(n, "level")).append(" - customer ").append(customer).append(" - ").append(run.companyCode()).append(" - run ").append(run.number()).append(" of ").append(Data.str(run.data(), "runDate")).append("\n\n");
            if (Data.str(n, "noticeText") != null && !Data.str(n, "noticeText").isBlank()) t.append(Data.str(n, "noticeText")).append("\n\n");
            for (Map<String, Object> l : lines) t.append(l.get("document")).append("  ").append(l.get("itemDate")).append("  ").append(l.get("currency")).append(" ").append(l.get("open")).append(" (minor units)\n");
            t.append("\nOverdue balance ").append(Data.lng(n, "overdueAmount")).append(" (minor units), oldest item ").append(Data.lng(n, "daysOverdue")).append(" days overdue.");
            if (Data.lng(n, "fee") > 0) t.append("\nFee recorded: ").append(Data.lng(n, "fee")).append(" (not posted).");
            if (n.get("interest") != null && Data.lng(n, "interest") > 0) t.append("\nInterest recorded: ").append(Data.lng(n, "interest")).append(" (not posted).");
            return Data.mapOf("run", run.number(), "status", run.status(), "customer", customer, "level", Data.lng(n, "level"), "lines", lines, "fee", Data.lng(n, "fee"), "interest", n.get("interest") == null ? 0L : Data.lng(n, "interest"), "text", t.toString());
        }
        throw new PlatformException.NotFound("Run " + run.number() + " has no notice for customer " + customer + ".");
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
