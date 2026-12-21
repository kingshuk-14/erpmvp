package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.CostCentreCommitmentApi;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Open order and requisition lines charged to a cost centre (CO-025). A released or partly received order contributes the part of each line not received yet; an approved requisition contributes its lines at the
 * estimated price, but only while mm.w1.line_cost_objects is on for its company (a converted requisition is replaced by its order, a cancelled or draft one counts nothing).
 */
@Component
public class CostCentreCommitments implements CostCentreCommitmentApi {
    private final RecordStores stores;
    private final ConfigApi config;

    public CostCentreCommitments(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    @Override
    public List<Commitment> openFor(String companyCode) {
        List<Commitment> out = new ArrayList<>();
        if (companyCode == null) return out;
        for (String status : List.of("RELEASED", "PARTIALLY_RECEIVED")) {
            for (Doc po : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.PO).company(companyCode).status(status).limit(20000))) {
                for (Map<String, Object> l : Data.lines(po.data())) {
                    if (!"COST_CENTER".equals(Data.str(l, "costObjectType")) || Data.str(l, "costObject") == null) continue;
                    long left = Data.lng(l, "qtyMilli") - Data.lng(l, "receivedMilli");
                    if (left <= 0) continue;
                    long value = Qty.value(left, Data.lng(l, "unitPrice"));
                    if (value <= 0) continue;
                    String d = Data.str(l, "deliveryDate");
                    out.add(new Commitment("PO", po.number(), Data.lng(l, "lineNo"), Data.str(l, "costObject"), companyCode, element(l), d == null ? po.docDate() : LocalDate.parse(d), value, po.currency()));
                }
            }
        }
        if (config.bool(MmW1.CFG_LINE_COST_OBJECTS, companyCode)) {
            for (Doc pr : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.PR).company(companyCode).status("APPROVED").limit(20000))) {
                for (Map<String, Object> l : Data.lines(pr.data())) {
                    if (!"COST_CENTER".equals(Data.str(l, "costObjectType")) || Data.str(l, "costObject") == null || l.get("estimatedPrice") == null) continue;
                    long value = Qty.value(Qty.milli(l, "qty"), Data.lng(l, "estimatedPrice"));
                    if (value <= 0) continue;
                    String d = Data.str(l, "requiredDate");
                    out.add(new Commitment("PR", pr.number(), Data.lng(l, "lineNo"), Data.str(l, "costObject"), companyCode, element(l), d == null ? pr.docDate() : LocalDate.parse(d), value, pr.currency()));
                }
            }
        }
        return out;
    }

    static String element(Map<String, Object> l) { return Data.str(l, "serviceType") != null ? Data.str(l, "serviceType") : Data.str(l, "material"); }
}
