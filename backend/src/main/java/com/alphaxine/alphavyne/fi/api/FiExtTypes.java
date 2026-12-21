package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;
import static com.alphaxine.alphavyne.fi.api.FiExt.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.ArrayList;
import java.util.List;

/** The later finance documents and reference data, apart from {@link FiDocTypes}: intercompany elimination (FI-010). */
final class FiExtTypes {
    private FiExtTypes() {}

    static List<DocType> docTypes() {
        List<DocType> out = new ArrayList<>();
        out.add(DocType.of(MODULE, ICELIM, "Intercompany elimination run").prefix("IE").statuses("DRAFT", "CALCULATED", "RELEASED", "CANCELLED").editable("DRAFT", "CALCULATED").company(null).date("asOf").currency(null).optionalLines()
                .field(new Field("companyCodes", "Group companies, comma separated (like 1000,2000)", Type.TEXT, true)).field(new Field("asOf", "Eliminate open items up to (date)", Type.DATE, true))
                .field(new Field("groupCurrency", "Group currency of the consolidation", Type.CURRENCY, true)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("calculate", "Calculate eliminations from the sub-ledgers", List.of("DRAFT", "CALCULATED"), "CALCULATED", P_ICELIM_RUN))
                .transition(new Transition("release", "Release for consolidation (locks the result)", List.of("CALCULATED"), "RELEASED", P_ICELIM_RELEASE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "CALCULATED"), "CANCELLED", P_ICELIM_CANCEL)).build());
        return out;
    }

    static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, TREASURY_ACCOUNT, "Treasury cash accounts (code = GL account of a bank or cash balance that counts in the cash position; optional minimum balance)",
                        List.of(new Field("companyCode", "Company code", Type.COMPANY, true), new Field("name", "Name (bank, purpose)", Type.TEXT, false), new Field("minBalance", "Minimum balance in the company currency (minor units); the forecast warns below it", Type.MONEY, false),
                        new Field("currency", "Currency of a foreign-currency bank account (blank = the company currency): the cash position then also shows the balance in this transaction currency (no revaluation)", Type.CURRENCY, false)), "treasuryaccount"),
                new RefKind(MODULE, IC_PARTNER, "Intercompany partners (code = business partner number that stands for a group company in the other companies' books)",
                List.of(new Field("companyCode", "Group company this partner represents", Type.COMPANY, true)), "icpartner"));
    }
}
