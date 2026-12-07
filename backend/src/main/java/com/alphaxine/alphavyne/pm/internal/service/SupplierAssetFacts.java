package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.src.api.AssetFacts;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** Publishes the equipment of a supplier and its breakdown history to sourcing (SRC-004), read live from the asset register and the notifications. */
@Service
public class SupplierAssetFacts implements AssetFacts {
    private final RecordStores stores;

    public SupplierAssetFacts(RecordStores stores) { this.stores = stores; }

    @Override
    public List<SupplierAsset> assetsOf(String vendor) {
        RecordStore s = stores.of("pm");
        List<Doc> notes = s.list(RecordStore.Query.of(PmDocTypes.NOTIFICATION).limit(100000));
        List<SupplierAsset> out = new ArrayList<>();
        for (Doc e : s.list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).limit(100000))) {
            if (!vendor.equals(Data.str(e.data(), "supplier"))) continue;
            long breakdowns = 0, open = 0;
            String last = null;
            for (Doc n : notes) {
                if (!e.number().equals(Data.str(n.data(), "equipment")) || "CANCELLED".equals(n.status())) continue;
                if (!"CLOSED".equals(n.status())) open++;
                if ("BREAKDOWN".equals(Data.str(n.data(), "type"))) {
                    breakdowns++;
                    String d = n.createdAt().atZone(ZoneOffset.UTC).toLocalDate().toString();
                    if (last == null || d.compareTo(last) > 0) last = d;
                }
            }
            out.add(new SupplierAsset(e.number(), Data.str(e.data(), "name"), Data.str(e.data(), "category"), Data.str(e.data(), "plant"), e.status(), breakdowns, open, last));
        }
        out.sort(java.util.Comparator.comparing(SupplierAsset::equipment));
        return out;
    }
}
