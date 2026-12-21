package com.alphaxine.alphavyne.crm.internal.migration;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV imports of the wave W2 CRM configuration: web forms and service rates. */
public final class CrmW2Importers {
    private CrmW2Importers() {}

    @Component public static class WebForms extends RefKindImporter { public WebForms(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmW2.WEB_FORM), "CRM_WEB_FORM", "Web forms", 1113); } }

    @Component public static class ServiceRates extends RefKindImporter { public ServiceRates(ReferenceApi refs) { super(refs, kindOf(new CrmDocTypes(), CrmW2.SERVICE_RATE), "CRM_SERVICE_RATE", "Service rates", 1114); } }
}
