package com.alphaxine.alphavyne.crm.internal.migration;

import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the wave B2 CRM reference data (competitors, loss reasons, ticket categories). */
public final class CrmB2Importers {
    private CrmB2Importers() {}

    @Component public static class Competitors extends RefKindImporter { public Competitors(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmB2.COMPETITOR), "CRM_COMPETITOR", "Competitors", 390); } }

    @Component public static class LossReasons extends RefKindImporter { public LossReasons(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmB2.LOSS_REASON), "CRM_LOSS_REASON", "Loss reasons", 391); } }

    @Component public static class TicketCategories extends RefKindImporter { public TicketCategories(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmB2.TICKET_CATEGORY), "CRM_TICKET_CATEGORY", "Ticket categories", 392); } }
}
