package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.mm.api.CostObjectCheck;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import org.springframework.stereotype.Component;

/** Lets Materials validate a reservation against the production order it is for. */
@Component
public class ProductionOrderCostObject implements CostObjectCheck {
    private final RecordStores stores;

    public ProductionOrderCostObject(RecordStores stores) { this.stores = stores; }

    @Override public String type() { return "PRODUCTION_ORDER"; }

    @Override public void validate(String id, String companyCode) {
        Doc o = stores.of("pp").find(PpDocTypes.PRODORDER, id).orElseThrow(() -> new PlatformException.Invalid("Production order " + id + " does not exist."));
        if (!o.status().equals("CREATED") && !o.status().equals("RELEASED") && !o.status().equals("IN_PROGRESS")) throw new PlatformException.Invalid("Production order " + id + " is " + o.status() + "; material cannot be reserved for it.");
        if (companyCode != null && o.companyCode() != null && !companyCode.equals(o.companyCode())) throw new PlatformException.Invalid("Production order " + id + " belongs to company " + o.companyCode() + ", not " + companyCode + ".");
    }
}
