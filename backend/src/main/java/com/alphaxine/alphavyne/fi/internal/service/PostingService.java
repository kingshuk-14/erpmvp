package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingPreview;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.DeterminationRule;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.PostingEvent;
import com.alphaxine.alphavyne.fi.internal.domain.PostingRef;
import com.alphaxine.alphavyne.fi.internal.store.DeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The posting engine behind {@link PostingApi}: business event + dimensions -> accounts (determination) -> balanced FI document,
 * written in the caller's transaction together with the source-document register entry and the document-flow links.
 * Everything that can fail is checked BEFORE the first write.
 */
@Service
public class PostingService implements PostingApi {
    static final Pattern MODULE = Pattern.compile("[a-z][a-z0-9_]{1,19}");
    static final Pattern TYPE = Pattern.compile("[A-Z][A-Z0-9_]{1,31}");

    private final DeterminationStore store;
    private final DeterminationService determination;
    private final LedgerService ledger;
    private final LedgerStore ledgerStore;
    private final DocumentLinks links;
    private final Clock clock;
    private final LedgerDimensionPolicy dimensions;

    public PostingService(DeterminationStore store, DeterminationService determination, LedgerService ledger, LedgerStore ledgerStore,
                          DocumentLinks links, Clock clock) {
        this(store, determination, ledger, ledgerStore, links, clock, LedgerDimensionPolicy.OFF);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PostingService(DeterminationStore store, DeterminationService determination, LedgerService ledger, LedgerStore ledgerStore,
                          DocumentLinks links, Clock clock, LedgerDimensionPolicy dimensions) {
        this.dimensions = dimensions;
        this.store = store;
        this.determination = determination;
        this.ledger = ledger;
        this.ledgerStore = ledgerStore;
        this.links = links;
        this.clock = clock;
    }

    /** The draft and the explanation of how its accounts were found. */
    private record Prepared(Draft draft, List<PostingPreview.Line> preview, String trace) {}

    // ---- post ------------------------------------------------------------------------------------------------------

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostingResult post(PostingRequest req) {
        List<String> errors = new ArrayList<>();
        sourceChecks(req, errors);
        Prepared p = errors.isEmpty() ? prepare(req, errors) : null;
        if (!errors.isEmpty()) throw new LedgerException(errors);

        String actor = actor(req.postedBy());
        PostingRef existing = store.postingRef(req.companyCode(), req.sourceModule(), req.sourceType(), req.sourceId(), req.businessEvent()).orElse(null);
        if (existing != null) {
            throw new PlatformException.Conflict("Document " + req.sourceType() + ":" + req.sourceId() + " was already posted for event "
                    + req.businessEvent() + " as FI document " + existing.entryNumber() + " in company code " + req.companyCode()
                    + ". Reverse that document first if it must be posted again.");
        }

        JournalEntry e = ledger.postFromModule(p.draft(), actor);
        boolean fresh = store.insertPostingRef(new PostingRef(req.companyCode(), req.sourceModule(), req.sourceType(), req.sourceId(),
                req.businessEvent(), e.number(), actor, Instant.now(clock).truncatedTo(ChronoUnit.MICROS), p.trace()));
        if (!fresh) throw new PlatformException.Conflict("Document " + req.sourceType() + ":" + req.sourceId() + " was posted concurrently.");

        DocumentRef fiDoc = new DocumentRef(BusinessEvents.FI_DOCUMENT, BusinessEvents.fiDocumentId(e.companyCode(), e.number()));
        links.link(new DocumentRef(req.sourceType(), req.sourceId()), fiDoc, DocumentLinks.Kind.FOLLOW_ON, e.companyCode(), actor);
        if (req.follows() != null) {
            for (DocumentRef f : req.follows()) links.link(f, fiDoc, DocumentLinks.Kind.FOLLOW_ON, e.companyCode(), actor);
        }
        return result(e, p.trace());
    }

    // ---- opening balances (data migration) ----------------------------------------------------------------------------------

    public static final String OPENING_EVENT = "OPENING_BALANCE";

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostingResult postOpening(com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest req) {
        List<String> errors = new ArrayList<>();
        if (req == null) throw new LedgerException("Opening balance request is missing.");
        if (req.sourceModule() == null || !MODULE.matcher(req.sourceModule()).matches()) errors.add("Source module is required (lower case, e.g. fi).");
        if (req.sourceType() == null || !TYPE.matcher(req.sourceType()).matches()) errors.add("Source document type is required (capitals, e.g. OPENING_BALANCE).");
        if (req.sourceId() == null || req.sourceId().isBlank()) errors.add("Source document id is required.");
        List<Draft.DraftLine> lines = new ArrayList<>();
        for (var l : req.lines() == null ? List.<com.alphaxine.alphavyne.fi.api.OpeningBalanceRequest.Line>of() : req.lines()) {
            lines.add(new Draft.DraftLine(l.account(), l.debit() > 0 ? l.debit() : null, l.credit() > 0 ? l.credit() : null, l.memo(), l.currency() == null || l.currency().isBlank() ? null : l.currency(), l.rate(),
                    l.partnerId() == null || l.partnerId().isBlank() ? null : l.partnerId()));
        }
        String narration = req.narration() == null || req.narration().isBlank() ? "Opening balances (data migration)" : req.narration().trim();
        Draft draft = new Draft(req.companyCode(), req.postingDate(), EntryType.MIGRATION, EntryScope.ALL, narration, req.reference() == null ? req.sourceType() + ":" + req.sourceId() : req.reference(), List.copyOf(lines), null);
        errors.addAll(errors.isEmpty() ? ledger.dryRun(draft) : List.of());
        if (!errors.isEmpty()) throw new LedgerException(errors);
        String actor = actor(req.postedBy());
        PostingRef existing = store.postingRef(req.companyCode(), req.sourceModule(), req.sourceType(), req.sourceId(), OPENING_EVENT).orElse(null);
        if (existing != null) throw new PlatformException.Conflict("Opening balance " + req.sourceType() + ":" + req.sourceId() + " was already posted as FI document " + existing.entryNumber() + ".");
        JournalEntry e = ledger.postFromModule(draft, actor);
        boolean fresh = store.insertPostingRef(new PostingRef(req.companyCode(), req.sourceModule(), req.sourceType(), req.sourceId(), OPENING_EVENT, e.number(), actor,
                Instant.now(clock).truncatedTo(ChronoUnit.MICROS), "explicit accounts (opening balance, data migration)"));
        if (!fresh) throw new PlatformException.Conflict("Opening balance " + req.sourceType() + ":" + req.sourceId() + " was posted concurrently.");
        links.link(new DocumentRef(req.sourceType(), req.sourceId()), new DocumentRef(BusinessEvents.FI_DOCUMENT, BusinessEvents.fiDocumentId(e.companyCode(), e.number())), DocumentLinks.Kind.FOLLOW_ON, e.companyCode(), actor);
        return result(e, "opening balance");
    }

    // ---- reverse -----------------------------------------------------------------------------------------------------

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostingResult reverse(ReversalRequest req) {
        List<String> errors = new ArrayList<>();
        if (req == null) throw new LedgerException("Reversal request is missing.");
        if (req.companyCode() == null || req.companyCode().isBlank()) errors.add("Company code is required.");
        if (req.documentNumber() == null || req.documentNumber().isBlank()) errors.add("FI document number is required.");
        if (req.sourceModule() == null || !MODULE.matcher(req.sourceModule()).matches()) errors.add("Source module is required (lower case, e.g. mm).");
        if (req.reason() == null || req.reason().isBlank()) errors.add("A reason is required to reverse a document.");
        if (!errors.isEmpty()) throw new LedgerException(errors);
        PostingRef ref = store.postingRefOfEntry(req.companyCode(), req.documentNumber()).orElse(null);
        if (ref == null) {
            throw new LedgerException("FI document " + req.documentNumber() + " was not posted through PostingApi; it cannot be reversed by a business module.");
        }
        if (!ref.sourceModule().equals(req.sourceModule())) {
            throw new LedgerException("FI document " + req.documentNumber() + " belongs to module " + ref.sourceModule() + "; module "
                    + req.sourceModule() + " may not reverse it.");
        }
        String actor = actor(req.postedBy());
        JournalEntry rev = ledger.reverse(req.companyCode(), req.documentNumber(), req.postingDate(), req.reason(), actor);
        links.link(new DocumentRef(BusinessEvents.FI_DOCUMENT, BusinessEvents.fiDocumentId(req.companyCode(), req.documentNumber())),
                new DocumentRef(BusinessEvents.FI_DOCUMENT, BusinessEvents.fiDocumentId(rev.companyCode(), rev.number())),
                DocumentLinks.Kind.REVERSAL, rev.companyCode(), actor);
        return result(rev, "reversal of " + req.documentNumber());
    }

    // ---- simulate ----------------------------------------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public PostingPreview simulate(PostingRequest req) {
        List<String> errors = new ArrayList<>();
        Prepared p = null;
        try {
            p = prepare(req, errors);
            if (p != null && errors.isEmpty()) {
                // Run the same ledger-side checks (periods, accounts, currencies, balance) as a real post, without writing.
                errors.addAll(ledger.dryRun(p.draft()));
            }
        } catch (LedgerException e) {
            errors.addAll(e.errors());
        }
        return new PostingPreview(errors.isEmpty(), List.copyOf(errors), p == null ? List.of() : p.preview());
    }

    // ---- shared ------------------------------------------------------------------------------------------------------------

    private void sourceChecks(PostingRequest r, List<String> errors) {
        if (r == null) { errors.add("Posting request is missing."); return; }
        if (r.sourceModule() == null || !MODULE.matcher(r.sourceModule()).matches()) errors.add("Source module is required (lower case, e.g. mm).");
        if (r.sourceType() == null || !TYPE.matcher(r.sourceType()).matches()) errors.add("Source document type is required (capitals, e.g. MM_GR).");
        if (r.sourceId() == null || r.sourceId().isBlank()) errors.add("Source document id is required.");
    }

    private static String actor(String given) {
        if (given != null && !given.isBlank()) return given;
        try { return CurrentUser.username(); } catch (PlatformException e) { return "system"; }
    }

    /** Determination and draft building. Adds problems to {@code errors}; returns null if the request cannot even be interpreted. */
    private Prepared prepare(PostingRequest r, List<String> errors) {
        if (r == null) { errors.add("Posting request is missing."); return null; }
        PostingEvent ev = r.businessEvent() == null ? null : store.event(r.businessEvent()).orElse(null);
        if (ev == null) errors.add("Business event " + r.businessEvent() + " does not exist.");
        else if (!ev.active()) errors.add("Business event " + ev.code() + " is switched off.");
        else if (!ev.postable()) errors.add("Business event " + ev.code() + " is internal to Finance and cannot be posted by a module.");
        Company co = r.companyCode() == null ? null : ledgerStore.company(r.companyCode()).orElse(null);
        if (co == null) errors.add("Company code " + r.companyCode() + " is not set up in Finance.");
        if (r.postingDate() == null) errors.add("Posting date is required.");
        if (r.currency() == null || r.currency().isBlank()) errors.add("Currency is required.");
        List<PostingRequest.Item> items = r.items() == null ? List.of() : r.items();
        if (items.isEmpty()) errors.add("At least one amount item is required.");
        Map<String, String> reqDims = r.dimensions() == null ? Map.of() : r.dimensions();
        for (String k : reqDims.keySet()) if (!DeterminationRule.DIMENSIONS.contains(k)) errors.add("Unknown dimension '" + k + "'; allowed: " + DeterminationRule.DIMENSIONS + ".");
        if (ev == null || !ev.postable() || co == null || !errors.isEmpty()) return null;

        Map<String, Account> accounts = new LinkedHashMap<>();
        ledgerStore.accounts().forEach(a -> accounts.put(a.code(), a));
        Set<String> assigned = ledgerStore.assignedAccounts(co.code());

        Set<String> components = new java.util.LinkedHashSet<>();
        for (PostingEvent.EventLine l : ev.lines()) components.add(l.component());
        for (PostingRequest.Item it : items) {
            if (it == null || it.component() == null || !components.contains(it.component())) {
                errors.add("Unknown amount component " + (it == null ? null : it.component()) + " for event " + ev.code() + "; valid: " + components + ".");
            } else if (it.amount() <= 0) {
                errors.add("Amount for component " + it.component() + " must be positive (minor units).");
            } else if (it.dimensions() != null) {
                for (String k : it.dimensions().keySet()) if (!DeterminationRule.DIMENSIONS.contains(k)) errors.add("Unknown dimension '" + k + "' on item " + it.component() + ".");
            }
        }
        boolean needsPartner = ev.lines().stream().anyMatch(l -> l.subledger() != null);
        if (needsPartner && (r.partnerId() == null || r.partnerId().isBlank())) errors.add("Event " + ev.code() + " posts to a sub-ledger: a business partner is required.");
        if (!errors.isEmpty()) return null;

        String local = co.localCurrency();
        String txnCurrency = r.currency().equals(local) ? null : r.currency();
        List<Draft.DraftLine> lines = new ArrayList<>();
        List<PostingPreview.Line> preview = new ArrayList<>();
        // A-1300: the ledger dimensions of the request and of an item (the item's win) reach the lines whose account does not forbid them (a cost object must not make the payable or bank line of the same document fail). Off = nothing.
        LedgerDimensionPolicy.Inheritance inherit = dimensions.inheritance(co.code(), accounts);
        StringBuilder trace = new StringBuilder();
        for (PostingEvent.EventLine tl : ev.lines()) {
            boolean any = false;
            for (PostingRequest.Item it : items) {
                if (!it.component().equals(tl.component())) continue;
                any = true;
                Map<String, String> dims = new LinkedHashMap<>(reqDims);
                if (it.dimensions() != null) dims.putAll(it.dimensions());
                try {
                    DeterminationService.Resolved res = determination.resolve(ev.code(), tl.accountKey(), co.code(), dims, accounts, assigned);
                    if (tl.subledger() != null && !tl.subledger().equals(res.account().reconType())) {
                        errors.add("Key " + tl.accountKey() + " resolved to account " + res.account().code() + ", which is not an " + tl.subledger() + " reconciliation account.");
                        continue;
                    }
                    String memo = it.memo() != null && !it.memo().isBlank() ? it.memo() : ev.description();
                    Long dr = tl.debit() ? it.amount() : null;
                    Long cr = tl.debit() ? null : it.amount();
                    LineDimensions ldims = inherit.of(res.account().code(), LineDimensions.merge(r.ledgerDimensions(), it.ledger()));
                    lines.add(new Draft.DraftLine(res.account().code(), dr, cr, memo, txnCurrency, txnCurrency == null ? null : r.exchangeRate(), tl.subledger() != null ? r.partnerId() : null, ldims));
                    preview.add(new PostingPreview.Line(tl.side(), tl.accountKey(), tl.component(), res.account().code(), res.account().name(),
                            it.amount(), r.currency(), res.rule().id(), res.rule().description(), tl.subledger() != null ? r.partnerId() : null));
                    if (trace.length() > 0) trace.append("; ");
                    trace.append(tl.accountKey()).append("->").append(res.account().code()).append(" (rule #").append(res.rule().id()).append(')');
                } catch (LedgerException ex) {
                    errors.addAll(ex.errors());
                }
            }
            if (!any && !tl.optional()) errors.add("Component " + tl.component() + " is required for event " + ev.code() + ".");
        }
        if (!errors.isEmpty()) return null;

        String narration = r.narration() != null && !r.narration().isBlank() ? r.narration().trim()
                : ev.description() + (r.sourceType() == null ? "" : " - " + r.sourceType() + " " + r.sourceId());
        String reference = r.reference() != null && !r.reference().isBlank() ? r.reference().trim()
                : (r.sourceType() == null ? "" : r.sourceType() + ":" + r.sourceId());
        Draft draft = new Draft(co.code(), r.postingDate(), EntryType.STANDARD, EntryScope.ALL, narration, reference, List.copyOf(lines), null);
        return new Prepared(draft, preview, trace.toString());
    }

    private PostingResult result(JournalEntry e, String trace) {
        Map<String, String> names = new LinkedHashMap<>();
        ledgerStore.accounts().forEach(a -> names.put(a.code(), a.name()));
        List<PostingResult.Line> lines = new ArrayList<>();
        for (JournalLine l : e.lines()) {
            lines.add(new PostingResult.Line(l.account(), names.getOrDefault(l.account(), ""), l.debit(), l.credit(), l.currency(),
                    l.txnDebit(), l.txnCredit(), l.partner()));
        }
        return new PostingResult(e.companyCode(), e.number(), e.seq(), BusinessEvents.FI_DOCUMENT,
                BusinessEvents.fiDocumentId(e.companyCode(), e.number()), e.date(), e.localCurrency(), List.copyOf(lines), trace);
    }
}
