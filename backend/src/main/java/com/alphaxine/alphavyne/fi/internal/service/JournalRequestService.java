package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Maker-checker for manual postings (FI-013). A parked journal (PARKJV) is prepared by the maker, validated against the ledger rules without
 * writing anything, and posted only by a DIFFERENT user who holds fi.parkjv.post (and, when an approval chain matches the amount, after the
 * chain approved). The rule "the maker cannot post their own journal" is not configurable. With the configuration item
 * fi.journal.maker_checker switched on, the direct manual endpoints (post and reverse an entry) are refused for that company, so every manual
 * posting and reversal goes through a parked journal. Postings made by business modules come from documents that carry their own
 * approvals (purchase order, payment run) and are not affected.
 */
@Service
public class JournalRequestService {
    private final LedgerService ledger;
    private final ConfigApi config;
    private final OrgDirectory org;

    public JournalRequestService(LedgerService ledger, ConfigApi config, OrgDirectory org) {
        this.ledger = ledger;
        this.config = config;
        this.org = org;
    }

    /** Called by the direct manual posting endpoints. */
    public void assertDirectPostingAllowed(String company) {
        if (config.bool(FiConfigKeys.MAKER_CHECKER, company))
            throw new PlatformException.Conflict("Maker-checker is switched on for company " + company + " (fi.journal.maker_checker): park the journal (Finance > Parked journals) and let a second person post it.");
    }

    Doc beforeSave(Doc d) {
        String company = d.companyCode();
        String ccy = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up."));
        String reverse = Data.str(d.data(), "reverseOf");
        long total = 0;
        if (reverse == null || reverse.isBlank()) {
            Draft draft = draft(d);
            List<String> errors = ledger.dryRun(draft);
            if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
            total = draft.lines().stream().mapToLong(Draft.DraftLine::debitOrZero).sum();
        } else if (Data.str(d.data(), "narration") == null) {
            throw new PlatformException.Invalid("A reversal needs the reason in the narration.");
        }
        return d.withCurrency(ccy).withAmount(total);
    }

    Doc post(Doc d, Principal by) {
        if (by.username().equals(d.createdBy()))
            throw new PlatformException.Conflict("Segregation of duties: you prepared journal " + d.number() + " and cannot post it; ask a second person with the permission fi.parkjv.post.");
        String reverse = Data.str(d.data(), "reverseOf");
        String number;
        if (reverse != null && !reverse.isBlank()) {
            LocalDate date = LocalDate.parse(Data.str(d.data(), "postingDate"));
            number = ledger.reverse(d.companyCode(), reverse.trim(), date, Data.str(d.data(), "narration"), by.username()).number();
        } else {
            number = ledger.post(draft(d), by.username()).number();
        }
        return d.put("entryNumber", number).put("postedBy", by.username()).put("preparedBy", d.createdBy());
    }

    private static Draft draft(Doc d) {
        List<Draft.DraftLine> lines = new ArrayList<>();
        String text = Data.str(d.data(), "linesText");
        if (text == null || text.isBlank()) throw new PlatformException.Invalid("Enter the journal lines, one per row: account,debit,credit,memo,partner[,costCentre,profitCentre,segment,project,wbs] (amounts in minor units).");
        int n = 0;
        for (String row : text.split("\\R")) {
            if (row.isBlank()) continue;
            n++;
            String[] c = row.split(",", -1);
            if (c.length < 3) throw new PlatformException.Invalid("Line " + n + ": expected account,debit,credit[,memo[,partner[,costCentre,profitCentre,segment,project,wbs]]].");
            // optional columns 6 to 10 (A-1300): cost centre, profit centre, segment, project, WBS element; ignored while fi.ledger.dimensions.enabled is off
            com.alphaxine.alphavyne.fi.api.LineDimensions dims = c.length > 5 ? com.alphaxine.alphavyne.fi.api.LineDimensions.of(c[5], c.length > 6 ? c[6] : null, c.length > 7 ? c[7] : null, c.length > 8 ? c[8] : null, c.length > 9 ? c[9] : null) : null;
            lines.add(new Draft.DraftLine(c[0].trim(), amount(c[1], n), amount(c[2], n), c.length > 3 ? c[3].trim() : "", null, null, c.length > 4 && !c[4].isBlank() ? c[4].trim() : null, dims));
        }
        return new Draft(d.companyCode(), LocalDate.parse(Data.str(d.data(), "postingDate")), EntryType.STANDARD, EntryScope.ALL, Data.str(d.data(), "narration"), d.number(), lines, null);
    }

    private static Long amount(String s, int line) {
        if (s == null || s.isBlank()) return null;
        try { return Long.parseLong(s.trim()); } catch (NumberFormatException e) { throw new PlatformException.Invalid("Line " + line + ": '" + s.trim() + "' is not a whole number of minor units."); }
    }

}
