package com.alphaxine.alphavyne.crm.api;

/**
 * Wave B1 CRM (CRM-007, 013, 016, 017, 023, 027, 045): names of reference kinds, configuration keys and permissions. Every switch defaults to OFF; with all of them off a lead, an opportunity and every
 * report behave exactly as before.
 */
public final class CrmB1 {
    private CrmB1() {}

    /** CRM-016: a sales process (pipeline) for a type of opportunity; stages may belong to one process and may require fields before an opportunity can be at the stage. */
    public static final String SALES_PROCESS = "SALES_PROCESS";
    /** CRM-013: which owners receive which leads: matching source, the pool of owners, a capacity per owner. */
    public static final String LEAD_ASSIGN_RULE = "LEAD_ASSIGN_RULE";

    public static final String[] OPP_TYPES = {"NEW_BUSINESS", "EXPANSION", "RENEWAL", "PARTNER"};
    public static final String[] LINE_KINDS = {"ONE_TIME", "RECURRING"};

    public static final String CFG_PROCESSES = "crm.pipeline.processes_enabled", CFG_SERVICE_LINES = "crm.opportunity.service_lines_enabled", CFG_ASSIGN = "crm.lead.assignment_enabled",
            CFG_QUOTE_PDF = "crm.quote.pdf_enabled", CFG_QUOTE_NAME = "crm.quote.company_name", CFG_QUOTE_ADDRESS = "crm.quote.company_address", CFG_QUOTE_TERMS = "crm.quote.terms", CFG_QUOTE_FOOTER = "crm.quote.footer";

    public static final String P_ANALYTICS_READ = "crm.analytics.read", P_DUPLICATES_READ = "crm.duplicates.read", P_TASKS_READ = "crm.tasks.read", P_QUOTE_PRINT = "crm.quote.print";
}
