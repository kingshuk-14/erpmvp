package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small helpers shared by the gap wave 3 Finance services: configuration rows (reference records), sign-off, effective dates and updates of stored documents. */
final class W3 {
    private W3() {}

    static RecordStore store(RecordStores s) { return s.of("fi"); }

    static Doc ref(RecordStores s, String kind, String code) { return code == null ? null : store(s).find("ref." + kind, code).orElse(null); }

    /** Active configuration rows of a kind. */
    static List<Doc> refs(RecordStores s, String kind) { return store(s).list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(20000)); }

    static boolean inForce(Doc d, LocalDate on) {
        String from = Data.str(d.data(), "effectiveFrom"), to = Data.str(d.data(), "effectiveTo");
        return on == null || ((from == null || !on.isBefore(LocalDate.parse(from))) && (to == null || !on.isAfter(LocalDate.parse(to))));
    }

    /** Sign-off of a configuration row is complete only with name, membership number and date (approval A-13). */
    static boolean signed(Doc d) { return Data.str(d.data(), "signOffName") != null && Data.str(d.data(), "signOffMembership") != null && Data.str(d.data(), "signOffDate") != null; }

    static Doc replaceData(Doc a, Map<String, Object> data, String by, Instant at) {
        return new Doc(a.id(), a.kind(), a.number(), a.companyCode(), a.status(), a.partnerId(), a.docDate(), a.currency(), a.amount(), data, a.createdBy(), a.createdAt(), by, at, a.version());
    }

    static Doc replace(Doc a, String status, Map<String, Object> data, String by, Instant at) {
        return new Doc(a.id(), a.kind(), a.number(), a.companyCode(), status, a.partnerId(), a.docDate(), a.currency(), a.amount(), data, a.createdBy(), a.createdAt(), by, at, a.version());
    }

    static void update(RecordStore st, Doc d) {
        if (!st.update(d)) throw new PlatformException.Conflict(d.kind() + " " + d.number() + " was changed by someone else; retry.");
    }

    static Map<String, Object> copy(Map<String, Object> m) { return new LinkedHashMap<>(m); }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> list(Map<String, Object> data, String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (data.get(key) instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) out.add(new LinkedHashMap<>((Map<String, Object>) m));
        return out;
    }

    static long gross(Doc asset) { return Data.lng(asset.data(), "acquisitionCost") + Data.lng(asset.data(), "revalAdj"); }
}
