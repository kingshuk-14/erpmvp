package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.SubledgerStore;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AP / AR sub-ledger skeleton: open items per business partner (created by postings to reconciliation accounts), clearing, and
 * the reconciliation of the sub-ledger with the general ledger.
 *
 * Clearing rules: items of ONE partner, ONE sub-ledger and ONE currency. If they net to zero they are all cleared. If they do not,
 * the item that carries the net amount stays open with that residual (partial payment); a foreign-currency residual keeps the
 * carrying item's own rate. Realised exchange differences: the local value of what is cleared that does not net to zero is posted
 * as a gain or loss (event FX_REALISED, accounts by determination) against the reconciliation account in local currency, and that
 * balancing item is cleared with the others, so the sub-ledger keeps agreeing with the general ledger (docs/DECISIONS.md).
 */
@Service
public class SubledgerService {
    private final SubledgerStore items;
    private final LedgerStore ledger;
    private final LedgerService ledgerService;
    private final DocumentLinks links;
    private final Clock clock;
    private final DeterminationService determination;

    public SubledgerService(SubledgerStore items, LedgerStore ledger, LedgerService ledgerService, DocumentLinks links, Clock clock, DeterminationService determination) {
        this.determination = determination;
        this.items = items;
        this.ledger = ledger;
        this.ledgerService = ledgerService;
        this.links = links;
        this.clock = clock;
    }

    public record ReconRow(String account, String name, String subledger, long glBalance, long subledgerBalance, long difference, int openItems) {}

    private static void checkType(String subledger) {
        if (!"AP".equals(subledger) && !"AR".equals(subledger)) throw new LedgerException("Sub-ledger must be AP or AR.");
    }

    @Transactional(readOnly = true)
    public List<OpenItem> openItems(String company, String subledger, String partner, boolean onlyOpen) {
        checkType(subledger);
        ledgerService.requireCompany(company);
        return items.items(company, subledger, partner == null || partner.isBlank() ? null : partner, onlyOpen);
    }

    /** The reference text of a posted document (for vendor invoices: the vendor's own invoice number), if any. */
    @Transactional(readOnly = true)
    public java.util.Optional<String> entryReference(String company, String entryNumber) {
        return ledger.findEntry(company, entryNumber).map(e -> e.reference());
    }

    /** The realised exchange difference of one invoice cleared (WP-06): its local value as booked, what was settled at the receipt rate, and the signed result (positive = gain). */
    public record Realised(String entryNumber, long clearedTxn, long bookedLocal, long settledLocal, long gainLoss) {}

    /** A clearing and, when it was cleared per invoice, the realised difference of each invoice. */
    public record ClearResult(Clearing clearing, List<Realised> realised) {}

    @Transactional
    public Clearing clear(String company, List<Long> ids, String note, String user) { return clear(company, ids, note, user, false).clearing(); }

    /**
     * Clears the items. With {@code perInvoice} (foreign-currency sales, WP-06, switch sd.fx.enabled) the realised exchange difference of a customer clearing is worked out and
     * posted for each invoice cleared (the receipt's local value is shared over the invoices in proportion to the amount cleared in the transaction currency), so a gain on one
     * invoice and a loss on another are not netted away; the total is the same as without it.
     */
    @Transactional
    public ClearResult clear(String company, List<Long> ids, String note, String user, boolean perInvoice) {
        Company co = ledgerService.requireCompany(company);
        if (ids == null || ids.size() < 2) throw new LedgerException("Select at least two open items to clear.");
        Set<Long> distinct = new LinkedHashSet<>(ids);
        if (distinct.size() != ids.size()) throw new LedgerException("An item was selected twice.");
        List<Long> sorted = new ArrayList<>(distinct);
        sorted.sort(Comparator.naturalOrder());   // consistent lock order
        List<OpenItem> locked = items.lockItems(company, sorted);
        if (locked.size() != sorted.size()) throw new LedgerException("One or more selected items do not exist in company code " + company + ".");

        OpenItem first = locked.get(0);
        List<String> errors = new ArrayList<>();
        for (OpenItem i : locked) {
            if (!i.open()) errors.add("Item " + i.id() + " is already cleared.");
            if (!i.subledger().equals(first.subledger())) errors.add("Items belong to different sub-ledgers (AP and AR).");
            if (!i.partnerId().equals(first.partnerId())) errors.add("Items belong to different business partners.");
            if (!i.currency().equals(first.currency())) errors.add("Items are in different currencies.");
        }
        if (!errors.isEmpty()) throw new LedgerException(errors.stream().distinct().toList());

        long netTxn = locked.stream().mapToLong(OpenItem::residualTxn).sum();
        long netLocal = locked.stream().mapToLong(OpenItem::residualLocal).sum();
        boolean hasPositive = locked.stream().anyMatch(i -> i.residualTxn() > 0);
        boolean hasNegative = locked.stream().anyMatch(i -> i.residualTxn() < 0);
        if (!(hasPositive && hasNegative)) throw new LedgerException("Select at least one invoice and one payment / credit memo: all items have the same sign.");
        boolean foreign = !first.currency().equals(co.localCurrency());

        OpenItem carrier = null;
        long carrierLocal = 0;   // local value that stays open on the carrier
        if (netTxn != 0) {
            long sign = Long.signum(netTxn);
            carrier = locked.stream().filter(i -> Long.signum(i.residualTxn()) == sign)
                    .max(Comparator.comparingLong(i -> Math.abs(i.residualTxn()))).orElseThrow();
            if (Math.abs(netTxn) > Math.abs(carrier.residualTxn())) throw new LedgerException("Items cannot be cleared against each other.");
            carrierLocal = foreign ? java.math.BigDecimal.valueOf(carrier.residualLocal()).multiply(java.math.BigDecimal.valueOf(netTxn))
                    .divide(java.math.BigDecimal.valueOf(carrier.residualTxn()), 0, java.math.RoundingMode.HALF_UP).longValueExact() : netTxn;
        }
        long fxDiff = netLocal - carrierLocal;   // realised exchange difference in local currency (0 for local-currency items)
        List<Realised> realised = perInvoice && foreign && "AR".equals(first.subledger()) ? realisedPerInvoice(locked, carrier, carrierLocal, netTxn) : List.of();
        boolean anyDiff = fxDiff != 0 || realised.stream().anyMatch(r -> r.gainLoss() != 0);
        if (anyDiff && locked.stream().map(OpenItem::accountCode).distinct().count() > 1)
            throw new LedgerException("These items sit on different reconciliation accounts and carry an exchange-rate difference; clear them per account.");

        long cid = items.insertClearing(new Clearing(0, company, first.subledger(), first.partnerId(), "MANUAL", note == null ? "" : note.trim(), now(),
                user == null ? "system" : user));
        String fxEntry = null;
        if (!realised.isEmpty() && anyDiff) fxEntry = postRealisedPerInvoice(co, first, realised, cid, user);
        else if (fxDiff != 0) fxEntry = postRealisedDifference(co, first, fxDiff, cid, user);
        for (OpenItem i : locked) {
            if (i == carrier) items.updateItem(i.id(), netTxn, carrierLocal, "OPEN", null);
            else items.updateItem(i.id(), 0, 0, "CLEARED", cid);
        }
        if (fxEntry != null) for (OpenItem b : items.itemsOfEntry(company, fxEntry)) items.updateItem(b.id(), 0, 0, "CLEARED", cid);
        // Document flow: every positive document (invoice) is followed by the clearing documents (payments, credit memos).
        for (OpenItem pos : locked) {
            if (pos.amountTxn() <= 0) continue;
            for (OpenItem neg : locked) {
                if (neg.amountTxn() >= 0 || neg.entryNumber().equals(pos.entryNumber())) continue;
                links.link(doc(company, pos.entryNumber()), doc(company, neg.entryNumber()), DocumentLinks.Kind.CLEARING, company, user);
            }
        }
        ledgerService.audit(user, "CLEARING", company + " " + first.subledger() + " partner " + first.partnerId() + ": items " + sorted
                + (carrier == null ? " cleared in full" : ", residual " + netTxn + " stays open on item " + carrier.id())
                + (fxEntry == null ? "" : ", realised exchange difference " + fxDiff + " " + co.localCurrency() + " posted as " + fxEntry
                + (realised.isEmpty() ? "" : " (per invoice: " + realised.stream().map(r -> r.entryNumber() + " " + r.gainLoss()).toList() + ")")));
        return new ClearResult(new Clearing(cid, company, first.subledger(), first.partnerId(), "MANUAL", note == null ? "" : note.trim(), now(), user), realised);
    }

    /**
     * Realised difference of each invoice in a customer clearing. Every item is cleared in full except the carrier, which is cleared by its residual minus what stays open.
     * The cleared receipts and credit memos carry one local value; it is shared over the invoices by cleared transaction amount (half up, the last invoice takes the rest).
     */
    private static List<Realised> realisedPerInvoice(List<OpenItem> locked, OpenItem carrier, long carrierLocal, long netTxn) {
        long recLocal = 0;
        List<long[]> inv = new ArrayList<>();   // {index, clearedTxn, clearedLocal}
        long invTxn = 0;
        for (int k = 0; k < locked.size(); k++) {
            OpenItem i = locked.get(k);
            long txn = i == carrier ? i.residualTxn() - netTxn : i.residualTxn(), loc = i == carrier ? i.residualLocal() - carrierLocal : i.residualLocal();
            if (i.residualTxn() > 0) { inv.add(new long[] {k, txn, loc}); invTxn += txn; } else recLocal += -loc;
        }
        List<Realised> out = new ArrayList<>();
        long allocated = 0;
        for (int n = 0; n < inv.size(); n++) {
            long[] v = inv.get(n);
            long share = n == inv.size() - 1 ? recLocal - allocated
                    : invTxn == 0 ? 0 : java.math.BigDecimal.valueOf(recLocal).multiply(java.math.BigDecimal.valueOf(v[1])).divide(java.math.BigDecimal.valueOf(invTxn), 0, java.math.RoundingMode.HALF_UP).longValueExact();
            allocated += share;
            out.add(new Realised(locked.get((int) v[0]).entryNumber(), v[1], v[2], share, share - v[2]));   // collected more than booked = gain
        }
        return out;
    }

    /** One balanced FI entry with a pair of lines per invoice that carries a difference: the reconciliation account against the realised gain or loss account. */
    private String postRealisedPerInvoice(Company co, OpenItem first, List<Realised> realised, long clearingId, String user) {
        Map<String, Account> accounts = new LinkedHashMap<>();
        ledger.accounts().forEach(a -> accounts.put(a.code(), a));
        Set<String> assigned = ledger.assignedAccounts(co.code());
        List<Draft.DraftLine> lines = new ArrayList<>();
        for (Realised r : realised) {
            if (r.gainLoss() == 0) continue;
            boolean gain = r.gainLoss() > 0;
            long amount = Math.abs(r.gainLoss());
            String pl = determination.resolve("FX_REALISED", gain ? "FX_REALISED_GAIN" : "FX_REALISED_LOSS", co.code(), Map.of(), accounts, assigned).account().code();
            String memo = "Realised FX difference on invoice " + r.entryNumber() + ", clearing " + clearingId;
            // AR: a gain leaves a credit balance on the reconciliation account to be cleared (debit it), a loss the opposite
            if (gain) { lines.add(new Draft.DraftLine(first.accountCode(), amount, null, memo).withPartner(first.partnerId())); lines.add(new Draft.DraftLine(pl, null, amount, memo)); }
            else { lines.add(new Draft.DraftLine(pl, amount, null, memo)); lines.add(new Draft.DraftLine(first.accountCode(), null, amount, memo).withPartner(first.partnerId())); }
        }
        return ledgerService.postFromModule(new Draft(co.code(), java.time.LocalDate.now(clock), EntryType.ADJUSTING, EntryScope.ALL,
                "Realised exchange difference per invoice on clearing " + clearingId + " (" + first.currency() + ")", "FXREAL-" + clearingId, lines, null),
                user == null ? "system" : user).number();
    }

    /** What an item looked like before a clearing: used to take the clearing back exactly. */
    public record Restore(long itemId, long residualTxn, long residualLocal) {}

    /**
     * Takes a clearing back (WP-02 unapply): every listed item must still be CLEARED by exactly this clearing; each is reopened with the residual it had before. The clearing row stays
     * as history and the take-back is audited. Refuses (nothing changed) if any item was cleared again or reopened since, or a residual is not a valid open state.
     */
    @Transactional
    public void restoreClearing(String company, long clearingId, List<Restore> before, String reason, String user) {
        ledgerService.requireCompany(company);
        if (before == null || before.size() < 2) throw new LedgerException("Nothing to restore.");
        if (reason == null || reason.isBlank()) throw new LedgerException("A reason is required to take a clearing back.");
        List<Long> sorted = new ArrayList<>(before.stream().map(Restore::itemId).distinct().sorted().toList());
        List<OpenItem> locked = items.lockItems(company, sorted);
        if (locked.size() != sorted.size()) throw new LedgerException("One or more items of clearing " + clearingId + " do not exist in company code " + company + ".");
        List<String> errors = new ArrayList<>();
        for (OpenItem i : locked) {
            if (i.open() || i.clearingId() == null || i.clearingId() != clearingId) errors.add("Item " + i.id() + " is not cleared by clearing " + clearingId + " any more (it was changed since); the clearing cannot be taken back.");
        }
        for (Restore r : before) {
            OpenItem i = locked.stream().filter(x -> x.id() == r.itemId()).findFirst().orElse(null);
            if (i != null && (r.residualTxn() == 0 || Long.signum(r.residualTxn()) != Long.signum(i.amountTxn()) || Math.abs(r.residualTxn()) > Math.abs(i.amountTxn())))
                errors.add("Item " + i.id() + ": the recorded residual " + r.residualTxn() + " is not valid for an item of " + i.amountTxn() + ".");
        }
        if (!errors.isEmpty()) throw new LedgerException(errors.stream().distinct().toList());
        for (Restore r : before) items.updateItem(r.itemId(), r.residualTxn(), r.residualLocal(), "OPEN", null);
        ledgerService.audit(user, "CLEARING_REVERSED", company + ": clearing " + clearingId + " taken back (items " + sorted + "): " + reason.trim());
    }

    /**
     * Books the realised exchange difference of a clearing. fxDiff is the local value left on the sub-ledger account by the cleared part
     * (AR: debit side, AP: credit side). AR: a positive remainder is a loss; AP: a positive remainder is a gain.
     * Returns the entry number; the balancing open item it creates is cleared by the caller.
     */
    private String postRealisedDifference(Company co, OpenItem first, long fxDiff, long clearingId, String user) {
        boolean ar = "AR".equals(first.subledger());
        boolean gain = ar ? fxDiff < 0 : fxDiff > 0;
        long amount = Math.abs(fxDiff);
        Map<String, Account> accounts = new LinkedHashMap<>();
        ledger.accounts().forEach(a -> accounts.put(a.code(), a));
        Set<String> assigned = ledger.assignedAccounts(co.code());
        String pl = determination.resolve("FX_REALISED", gain ? "FX_REALISED_GAIN" : "FX_REALISED_LOSS", co.code(), Map.of(), accounts, assigned).account().code();
        String memo = "Realised FX difference, clearing " + clearingId;

        boolean debitRecon = ar ? fxDiff < 0 : fxDiff > 0;
        List<Draft.DraftLine> lines = List.of(
                debitRecon ? new Draft.DraftLine(first.accountCode(), amount, null, memo).withPartner(first.partnerId()) : new Draft.DraftLine(pl, amount, null, memo),
                debitRecon ? new Draft.DraftLine(pl, null, amount, memo) : new Draft.DraftLine(first.accountCode(), null, amount, memo).withPartner(first.partnerId()));
        return ledgerService.postFromModule(new Draft(co.code(), java.time.LocalDate.now(clock), EntryType.ADJUSTING, EntryScope.ALL,
                "Realised exchange difference on clearing " + clearingId + " (" + first.currency() + ")", "FXREAL-" + clearingId, lines, null),
                user == null ? "system" : user).number();
    }

    private static DocumentRef doc(String company, String number) { return new DocumentRef(BusinessEvents.FI_DOCUMENT, BusinessEvents.fiDocumentId(company, number)); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    /**
     * Per reconciliation account: general-ledger balance versus the sum of the open items. They must agree; a difference means
     * something was posted to the account without going through the sub-ledger (the database makes that impossible for new
     * postings; the check also guards against old data).
     */
    @Transactional(readOnly = true)
    public List<ReconRow> reconciliation(String company) {
        ledgerService.requireCompany(company);
        Set<String> assigned = ledger.assignedAccounts(company);
        Map<String, LedgerStore.Balance> gl = ledger.balances(company, Ledger.IND_AS, null, null);
        Map<String, List<OpenItem>> open = new LinkedHashMap<>();
        for (String type : List.of("AR", "AP")) {
            for (OpenItem i : items.items(company, type, null, true)) open.computeIfAbsent(i.accountCode(), k -> new ArrayList<>()).add(i);
        }
        List<ReconRow> out = new ArrayList<>();
        for (Account a : ledger.accounts()) {
            if (a.reconType() == null || !assigned.contains(a.code())) continue;
            LedgerStore.Balance b = gl.getOrDefault(a.code(), new LedgerStore.Balance(0, 0));
            long glNet = b.debit() - b.credit();
            List<OpenItem> list = open.getOrDefault(a.code(), List.of());
            long sub = list.stream().mapToLong(OpenItem::residualLocal).sum();
            if (a.reconType().equals("AP")) sub = -sub;   // AP items are credit-positive; the GL net is debit minus credit
            out.add(new ReconRow(a.code(), a.name(), a.reconType(), glNet, sub, glNet - sub, list.size()));
        }
        return out;
    }
}
