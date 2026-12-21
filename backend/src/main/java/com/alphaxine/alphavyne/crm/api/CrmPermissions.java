package com.alphaxine.alphavyne.crm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CrmPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "crm.module.access";
    public static final String FORECAST_READ = "crm.forecast.read";
    public static final String CUSTOMER360_READ = "crm.customer360.read";
    public static final String SLA_READ = "crm.sla.read";
    public static final String CAMPAIGN_RESPONSE_READ = "crm.campaignresponse.read";
    public static final String CHURN_READ = "crm.churn.read";
    public static final String FLOW = "crm.flow.create";

    @Override
    public List<PermissionDef> permissions() {
        List<PermissionDef> base = RecordPermissions.forModule(new CrmDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the CRM module"), new PermissionDef(FORECAST_READ, "View the weighted pipeline forecast"),
                new PermissionDef(CUSTOMER360_READ, "View the customer 360 (contacts, opportunities, tickets, sales documents, receivables)"), new PermissionDef(SLA_READ, "View the service SLA overview"),
                new PermissionDef(CAMPAIGN_RESPONSE_READ, "View campaign response"), new PermissionDef(CHURN_READ, "View churn and renewal risk of a customer account"), new PermissionDef(FLOW, "Convert leads and hand opportunities over to Sales"));
        java.util.Set<String> have = new java.util.HashSet<>();
        base.forEach(d -> have.add(d.code()));
        List<PermissionDef> out = new java.util.ArrayList<>(base);
        for (PermissionDef d : CrmA1Types.permissions()) if (have.add(d.code())) out.add(d);
        for (PermissionDef d : CrmB1Types.permissions()) if (have.add(d.code())) out.add(d);
        return out;
    }
}
