package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.mm.api.CostObjectCheck;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import org.springframework.stereotype.Component;

/** Lets Materials validate a reservation against the maintenance order it is for (spare parts reservation). */
@Component
public class MaintenanceOrderCostObject implements CostObjectCheck {
    private final RecordStores stores;

    public MaintenanceOrderCostObject(RecordStores stores) { this.stores = stores; }

    @Override public String type() { return "MAINTENANCE_ORDER"; }

    @Override public void validate(String id, String companyCode) {
        Doc o = stores.of("pm").find(PmDocTypes.ORDER, id).orElseThrow(() -> new PlatformException.Invalid("Maintenance order " + id + " does not exist."));
        if (!o.status().equals("CREATED") && !o.status().equals("RELEASED")) throw new PlatformException.Invalid("Maintenance order " + id + " is " + o.status() + "; spare parts cannot be reserved for it.");
        if (companyCode != null && o.companyCode() != null && !companyCode.equals(o.companyCode())) throw new PlatformException.Invalid("Maintenance order " + id + " belongs to company " + o.companyCode() + ", not " + companyCode + ".");
    }
}
