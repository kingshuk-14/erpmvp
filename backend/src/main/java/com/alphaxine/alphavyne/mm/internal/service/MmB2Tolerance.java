package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmB2;
import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.List;
import java.util.Map;

/** MM-073: tolerance keys with a soft (warning) and a hard (block) limit per tolerance group, used by invoice verification while mm.b2.tolerance_keys is on. */
final class MmB2Tolerance {
    /** @param soft up to this the difference is silent; @param hard up to this it is a warning; above it the invoice is blocked. */
    record Limits(long soft, long hard, boolean fromKey) {}

    private final RecordStores stores;
    private final ConfigApi config;

    MmB2Tolerance(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    boolean on(String company) { return config.bool(MmB2.CFG_TOLERANCE_KEYS, company); }

    String group(String company, String vendor) {
        return stores.of("mm").list(RecordStore.Query.of(MmAwardTypes.VENDORPURCH).partner(vendor).limit(50)).stream().filter(x -> company.equals(x.companyCode())).map(x -> Data.str(x.data(), "toleranceGroup")).filter(g -> g != null).findFirst().orElse(null);
    }

    /** The limits of a key type for the group: the group's own row, else the default (blank group) row, else null (the caller keeps the flat tolerance as the hard limit). */
    Limits limits(String keyType, String group) {
        List<Doc> rows = stores.of("mm").list(RecordStore.Query.of("ref." + MmB2Types.TOLERANCE_KEY).status("ACTIVE").limit(500));
        Doc pick = rows.stream().filter(r -> keyType.equals(Data.str(r.data(), "keyType")) && group != null && group.equals(Data.str(r.data(), "toleranceGroup"))).findFirst()
                .orElse(rows.stream().filter(r -> keyType.equals(Data.str(r.data(), "keyType")) && Data.str(r.data(), "toleranceGroup") == null).findFirst().orElse(null));
        return pick == null ? null : new Limits(Data.lng(pick.data(), "softLimit"), Data.lng(pick.data(), "hardLimit"), true);
    }
}
