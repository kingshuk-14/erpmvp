package com.alphaxine.alphavyne.crm.internal.migration;

import com.alphaxine.alphavyne.crm.api.CrmB1;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the wave B1 CRM reference data (sales processes, lead assignment rules). */
public final class CrmB1Importers {
    private CrmB1Importers() {}

    @Component public static class SalesProcesses extends RefKindImporter { public SalesProcesses(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmB1.SALES_PROCESS), "CRM_SALES_PROCESS", "Sales processes", 140); } }

    @Component public static class AssignRules extends RefKindImporter { public AssignRules(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmB1.LEAD_ASSIGN_RULE), "CRM_LEAD_ASSIGN_RULE", "Lead assignment rules", 141); } }
}
