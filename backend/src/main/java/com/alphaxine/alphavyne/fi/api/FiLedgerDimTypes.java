package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Wave A2 Finance reference kinds: the field control of ledger dimensions per account (A-1300). Ships empty; nothing here is a statutory value. */
final class FiLedgerDimTypes {
    private FiLedgerDimTypes() {}

    static List<RefKind> refKinds() {
        String[] s = {FiLedgerDims.REQUIRED, FiLedgerDims.OPTIONAL, FiLedgerDims.FORBIDDEN};
        return List.of(new RefKind(MODULE, FiLedgerDims.LEDGER_DIM_RULE,
                "Ledger dimension control per account (code = the six-digit account): for each dimension REQUIRED, OPTIONAL (blank) or FORBIDDEN on the lines of that account, and the default to fill when a line names none. Used only when fi.ledger.dimensions.enabled is on; an account without a rule is OPTIONAL for every dimension unless fi.ledger.dimensions.required.expense / .income name it",
                List.of(Field.enumOf("costCentre", "Cost centre", false, s), Field.enumOf("profitCentre", "Profit centre", false, s), Field.enumOf("segment", "Segment", false, s),
                        Field.enumOf("project", "Project", false, s), Field.enumOf("wbs", "WBS element", false, s),
                        new Field("defaultCostCentre", "Default cost centre (filled when the line has none)", Type.TEXT, false), new Field("defaultProfitCentre", "Default profit centre (when none is given or derived)", Type.TEXT, false),
                        new Field("defaultSegment", "Default segment (when none is given or derived)", Type.TEXT, false), new Field("note", "Note", Type.TEXT, false)), "ledgerdimrule"));
    }
}
