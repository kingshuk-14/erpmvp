package com.alphaxine.alphavyne.co.internal.migration;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave W3 Controlling reference data. */
public final class CoW3Importers {
    private CoW3Importers() {}

    @Component
    public static class PaConcerns extends RefKindImporter {
        public PaConcerns(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoPa.CONCERN), "PA_CONCERN", "Operating concerns", 2000); }
    }

    @Component
    public static class PaCharacteristics extends RefKindImporter {
        public PaCharacteristics(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoPa.CHARACTERISTIC), "PA_CHARACTERISTIC", "Profitability characteristics", 2001); }
    }

    @Component
    public static class PaValueFields extends RefKindImporter {
        public PaValueFields(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoPa.VALUE_FIELD), "PA_VALUE_FIELD", "Profitability value fields", 2002); }
    }

    @Component
    public static class PaDerivations extends RefKindImporter {
        public PaDerivations(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), CoPa.DERIVATION), "PA_DERIVATION", "Profitability derivation rules", 2003); }
    }

    @Component
    public static class IcAgreements extends RefKindImporter {
        public IcAgreements(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoIc.AGREEMENT), "CO_IC_AGREEMENT", "Intercompany recharge agreements", 2004); }
    }

    @Component
    public static class OverheadRules extends RefKindImporter {
        public OverheadRules(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoOverhead.RULE), "CO_OVERHEAD_RULE", "Overhead costing rules", 2005); }
    }

    @Component
    public static class PayrollMaps extends RefKindImporter {
        public PayrollMaps(ReferenceApi refs) { super(refs, kindOf(new CoDocTypes(), com.alphaxine.alphavyne.co.api.CoPayroll.MAP), "CO_PAYROLL_MAP", "Payroll component mappings", 2006); }
    }
}
