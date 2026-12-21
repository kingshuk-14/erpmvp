package com.alphaxine.alphavyne.platform.masterdata.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class MasterDataPermissions implements PermissionProvider {
    public static final String BP_READ = "masterdata.business_partner.read";
    public static final String BP_CREATE = "masterdata.business_partner.create";
    public static final String BP_UPDATE = "masterdata.business_partner.update";
    public static final String MATERIAL_READ = "masterdata.material.read";
    public static final String MATERIAL_CREATE = "masterdata.material.create";
    public static final String MATERIAL_UPDATE = "masterdata.material.update";
    public static final String CHANGE_READ = "masterdata.change.read", CHANGE_APPROVE = "masterdata.change.approve";
    public static final String IMPORT_RUN = "masterdata.import.run";
    public static final String UOM_READ = "masterdata.uom.read";
    public static final String UOM_CREATE = "masterdata.uom.create";
    public static final String CURRENCY_READ = "masterdata.currency.read";
    public static final String CURRENCY_CREATE = "masterdata.currency.create";
    public static final String EXCHANGE_RATE_READ = "masterdata.exchange_rate.read";
    public static final String EXCHANGE_RATE_CREATE = "masterdata.exchange_rate.create";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(IMPORT_RUN, "Import master data from CSV (dry run and real run)"),
                new PermissionDef(BP_READ, "View business partners"),
                new PermissionDef(BP_CREATE, "Create business partners"),
                new PermissionDef(BP_UPDATE, "Change business partners"),
                new PermissionDef(CHANGE_READ, "See business partner change requests and possible duplicates"),
                new PermissionDef(CHANGE_APPROVE, "Approve or reject a business partner change request made by someone else"),
                new PermissionDef(MATERIAL_READ, "View materials"),
                new PermissionDef(MATERIAL_CREATE, "Create materials"),
                new PermissionDef(MATERIAL_UPDATE, "Change materials"),
                new PermissionDef(UOM_READ, "View units of measure"),
                new PermissionDef(UOM_CREATE, "Create units of measure"),
                new PermissionDef(CURRENCY_READ, "View currencies"),
                new PermissionDef(CURRENCY_CREATE, "Create currencies"),
                new PermissionDef(EXCHANGE_RATE_READ, "View exchange rates"),
                new PermissionDef(EXCHANGE_RATE_CREATE, "Add exchange rates (history is never edited)"));
    }
}
