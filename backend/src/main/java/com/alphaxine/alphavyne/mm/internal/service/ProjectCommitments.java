package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.ProjectCommitmentApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Open purchase order lines charged to a project (PS-015). A released or partly received order contributes the part of each line that is not received yet. */
@Component
public class ProjectCommitments implements ProjectCommitmentApi {
    private final RecordStores stores;
    private final ConfigApi config;

    public ProjectCommitments(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    @Override
    public List<Commitment> openFor(String project) {
        List<Commitment> out = new ArrayList<>();
        if (project == null) return out;
        for (String status : List.of("RELEASED", "PARTIALLY_RECEIVED")) {
            for (Doc po : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.PO).status(status).limit(20000))) {
                for (Map<String, Object> l : Data.lines(po.data())) {
                    if (!"PROJECT".equals(Data.str(l, "costObjectType")) || !project.equals(Data.str(l, "costObject"))) continue;
                    long left = Data.lng(l, "qtyMilli") - Data.lng(l, "receivedMilli");
                    if (left <= 0) continue;
                    long value = Qty.value(left, Data.lng(l, "unitPrice"));
                    if (value <= 0) continue;
                    String d = Data.str(l, "deliveryDate");
                    String element = Data.str(l, "serviceType") != null ? Data.str(l, "serviceType") : Data.str(l, "material");
                    out.add(new Commitment(po.number(), Data.lng(l, "lineNo"), project, Data.str(l, "wbs"), element, d == null ? po.docDate() : LocalDate.parse(d), value, po.currency()));
                }
            }
        }
        for (Doc pr : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.PR).status("APPROVED").limit(20000))) {   // wave W1: approved requisitions that are not converted yet
            if (!config.bool(MmW1.CFG_LINE_COST_OBJECTS, pr.companyCode())) continue;
            for (Map<String, Object> l : Data.lines(pr.data())) {
                if (!"PROJECT".equals(Data.str(l, "costObjectType")) || !project.equals(Data.str(l, "costObject")) || l.get("estimatedPrice") == null) continue;
                long value = Qty.value(Qty.milli(l, "qty"), Data.lng(l, "estimatedPrice"));
                if (value <= 0) continue;
                String d = Data.str(l, "requiredDate");
                out.add(new Commitment(pr.number(), Data.lng(l, "lineNo"), project, Data.str(l, "wbs"), Data.str(l, "material"), d == null ? pr.docDate() : LocalDate.parse(d), value, pr.currency(), "PR"));
            }
        }
        return out;
    }
}
