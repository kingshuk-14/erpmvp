package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the two journal importers (opening balances, open items) share: grouping rows into journals, mapping the ledger's line errors back to rows, reversal on rollback. */
final class OpeningSupport {
    private static final Pattern LINE_ERROR = Pattern.compile("^Line (\\d+): (.*)$", Pattern.DOTALL);

    private OpeningSupport() {}

    /** Local currency minor units of a company code, or -1 when the company is unknown (the caller reports it). */
    static int minorUnits(OrgDirectory org, MasterDataDirectory md, String currency) { return md.currencyMinorUnits(currency).orElse(-1); }

    static <T> Map<String, List<T>> group(List<T> items, java.util.function.Function<T, String> key) {
        Map<String, List<T>> out = new LinkedHashMap<>();
        for (T i : items) out.computeIfAbsent(key.apply(i), k -> new ArrayList<>()).add(i);
        return out;
    }

    /**
     * Runs the ledger's own dry run (periods, accounts assigned, currencies, rates, balance) on a draft whose first {@code lineRows.size()} lines came one from each
     * row, in order; "Line n" problems go to row n, everything else to the first row of the journal.
     */
    static void dryRun(LedgerService ledger, Draft draft, List<ImportRow> lineRows) {
        for (String e : ledger.dryRun(draft)) {
            Matcher m = LINE_ERROR.matcher(e);
            if (m.matches() && Integer.parseInt(m.group(1)) <= lineRows.size()) lineRows.get(Integer.parseInt(m.group(1)) - 1).error(m.group(2));
            else lineRows.get(0).error(e);
        }
    }

    /** Reverses each distinct "company:number" reference once (the posting API refuses a document that is not its own or already reversed). */
    static void reverse(PostingApi posting, ImportContext cx, List<CommittedRow> rows, String what) {
        Set<String> done = new LinkedHashSet<>();
        for (CommittedRow c : rows) {
            if (!done.add(c.ref())) continue;
            int i = c.ref().indexOf(':');
            posting.reverse(new ReversalRequest(c.ref().substring(0, i), c.ref().substring(i + 1), null, what + " rolled back (data migration batch " + cx.batchId() + ")", "fi", cx.user().username()));
        }
    }
}
