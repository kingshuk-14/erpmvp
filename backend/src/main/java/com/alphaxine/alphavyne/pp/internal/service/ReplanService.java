package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Automatic re-planning after a defect (PP-007, wave 9b, A-903): with pp.rework.replan_mrp on, the plant's MRP is run again once a defect was reported, so the replacement
 * quantity is netted with everything else at once. It is a separate step on purpose: the defect report stays committed whatever the run says, and a user without the
 * pp.mrp.run permission only gets a note that planning was not re-run. Off = nothing happens.
 */
@Service
public class ReplanService {
    private final MrpService mrp;
    private final RecordStores stores;
    private final ConfigApi config;

    public ReplanService(MrpService mrp, RecordStores stores, ConfigApi config) { this.mrp = mrp; this.stores = stores; this.config = config; }

    public Map<String, Object> afterDefect(String orderNumber, Principal by) {
        Map<String, Object> out = new LinkedHashMap<>();
        Doc o = stores.of("pp").find(PpDocTypes.PRODORDER, orderNumber).orElse(null);
        if (o == null || !config.bool(PpModuleConfig.Keys.REPLAN_MRP, o.companyCode())) { out.put("replanned", false); return out; }
        if (!by.has(PpDocTypes.P_MRP_RUN)) { out.put("replanned", false); out.put("note", "Planning was not re-run: you do not hold " + PpDocTypes.P_MRP_RUN + "."); return out; }
        try {
            Doc run = mrp.run(Data.str(o.data(), "plant"), o.companyCode(), Data.str(o.data(), "storageLocation"), by);
            out.put("replanned", true); out.put("run", run.number());
        } catch (PlatformException e) {
            out.put("replanned", false); out.put("note", "Planning was not re-run: " + e.getMessage());
        }
        return out;
    }
}
