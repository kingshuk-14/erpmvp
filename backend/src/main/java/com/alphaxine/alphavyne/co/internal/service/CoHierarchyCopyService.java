package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** CO-011: copy a hierarchy to a new one (a what-if or next-year version) and change many nodes at once (swap a member, move the children of a node). Every result goes through the same checks as a hierarchy saved by hand. */
@Service
public class CoHierarchyCopyService {
    private final RecordStores stores;
    private final HierarchyService hierarchies;
    private final NumberingApi numbering;
    private final Clock clock;

    public CoHierarchyCopyService(RecordStores stores, HierarchyService hierarchies, NumberingApi numbering, Clock clock) { this.stores = stores; this.hierarchies = hierarchies; this.numbering = numbering; this.clock = clock; }

    private RecordStore store() { return stores.of("co"); }

    private Doc hier(String number) { return store().find(CoDocTypes.HIERARCHY, number).orElseThrow(() -> new PlatformException.NotFound("Hierarchy " + number + " does not exist.")); }

    public Doc copy(String source, String name, String actor) {
        Doc s = hier(source);
        if (name == null || name.isBlank()) throw new PlatformException.Invalid("Give the new hierarchy a name.");
        Map<String, Object> m = new LinkedHashMap<>(s.data());
        m.put("name", name.trim());
        m.put("copiedFrom", s.number());
        Doc probe = hierarchies.beforeSave(s.withData(m));
        Instant now = Instant.now(clock);
        return store().insert(new Doc(0, CoDocTypes.HIERARCHY, numbering.next("CO_" + CoDocTypes.HIERARCHY, "*", 0), s.companyCode(), "ACTIVE", null, s.docDate(), s.currency(), 0, probe.data(), actor, now, actor, now, 0));
    }

    /** @param memberFrom replaced by memberTo wherever it is a member; @param parentFrom every node under it moves under parentTo (blank = the root). Either pair or both; returns the changed hierarchy and the count of changed nodes. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> massChange(String number, String memberFrom, String memberTo, String parentFrom, String parentTo, String actor) {
        Doc h = hier(number);
        boolean members = memberFrom != null && !memberFrom.isBlank(), parents = parentFrom != null && !parentFrom.isBlank();
        if (!members && !parents) throw new PlatformException.Invalid("Name a member to replace or a parent whose nodes move.");
        if (members && (memberTo == null || memberTo.isBlank())) throw new PlatformException.Invalid("Name the member that replaces " + memberFrom + ".");
        List<Object> lines = new ArrayList<>();
        int changed = 0;
        for (Map<String, Object> l : Data.lines(h.data())) {
            Map<String, Object> n = new LinkedHashMap<>(l);
            boolean c = false;
            if (members && memberFrom.equals(Data.str(l, "member"))) { n.put("member", memberTo); c = true; }
            if (parents && parentFrom.equals(Data.str(l, "parent"))) { if (parentTo == null || parentTo.isBlank()) n.remove("parent"); else n.put("parent", parentTo); c = true; }
            if (c) changed++;
            lines.add(n);
        }
        if (changed == 0) throw new PlatformException.Invalid("Nothing in hierarchy " + number + " matches; nothing was changed.");
        Map<String, Object> m = new LinkedHashMap<>(h.data());
        m.put("lines", lines);
        Doc checked = hierarchies.beforeSave(h.withData(m));   // refuses a duplicate member, a missing parent, a cycle
        store().update(new Doc(h.id(), h.kind(), h.number(), h.companyCode(), h.status(), h.partnerId(), h.docDate(), h.currency(), h.amount(), checked.data(), h.createdBy(), h.createdAt(), actor, Instant.now(clock), h.version()));
        return Data.mapOf("hierarchy", number, "changed", (long) changed);
    }
}
