package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.mm.api.CostObjectCheck;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import org.springframework.stereotype.Component;

/** Lets Materials validate a reservation against the project it is for. */
@Component
public class ProjectCostObject implements CostObjectCheck {
    private final RecordStores stores;

    public ProjectCostObject(RecordStores stores) { this.stores = stores; }

    @Override public String type() { return "PROJECT"; }

    @Override public void validate(String id, String companyCode) {
        Doc p = stores.of("ps").find(PsDocTypes.PROJECT, id).orElseThrow(() -> new PlatformException.Invalid("Project " + id + " does not exist."));
        if (!p.status().equals("PLANNED") && !p.status().equals("ACTIVE")) throw new PlatformException.Invalid("Project " + id + " is " + p.status() + "; material cannot be reserved for it.");
        if (companyCode != null && p.companyCode() != null && !companyCode.equals(p.companyCode())) throw new PlatformException.Invalid("Project " + id + " belongs to company " + p.companyCode() + ", not " + companyCode + ".");
    }
}
