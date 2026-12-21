package com.alphaxine.alphavyne.ps.internal.migration;

import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW2;
import org.springframework.stereotype.Component;

/** CSV import of the gap wave 2 Project System reference data. */
public final class PsW2Importers {
    private PsW2Importers() {}

    @Component
    public static class Assignments extends RefKindImporter {
        public Assignments(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW2.ASSIGNMENT), "PS_ASSIGNMENT", "Assignments of employees to projects", 1900); }
    }

    @Component
    public static class Slas extends RefKindImporter {
        public Slas(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW2.SLA), "PS_SLA", "Service level agreements", 1901); }
    }

    @Component
    public static class WbsDocuments extends RefKindImporter {
        public WbsDocuments(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW2.WBS_DOCUMENT), "PS_WBS_DOCUMENT", "Project documents linked to WBS elements", 1902); }
    }

    @Component
    public static class InterestRates extends RefKindImporter {
        public InterestRates(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW2.INTEREST_RATE), "PS_INTEREST_RATE", "Project interest rates", 1903); }
    }

    @Component
    public static class OrderLinks extends RefKindImporter {
        public OrderLinks(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW2.ORDER_LINK), "PS_ORDER_LINK", "Sales orders linked to projects", 1905); }
    }

    @Component
    public static class MaterialReqs extends RefKindImporter {
        public MaterialReqs(ReferenceApi refs) { super(refs, kindOf(new PsDocTypes(), PsW2.MATERIAL_REQ), "PS_MATERIAL_REQ", "Material requirements of projects", 1906); }
    }
}
