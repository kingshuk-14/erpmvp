package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Functional locations (PM-001): a hierarchy of sites, buildings, lines, stations or fleet groups the equipment is installed at; equipment keeps its own equipment hierarchy besides. */
@Service
public class FunctionalLocationService {
    static final int MAX_DEPTH = 12;
    private final RecordStores stores;

    public FunctionalLocationService(RecordStores stores) { this.stores = stores; }

    RecordStore store() { return stores.of("pm"); }

    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String parent = Data.str(d.data(), "parent");
        if (parent != null) {
            Set<String> seen = new HashSet<>();
            String cur = parent;
            int depth = 0;
            while (cur != null) {
                if (cur.equals(d.number()) || !seen.add(cur)) { errors.add("The location hierarchy would contain a cycle."); break; }
                if (++depth > MAX_DEPTH) { errors.add("The location hierarchy is deeper than " + MAX_DEPTH + " levels."); break; }
                Optional<Doc> p = store().find(PmDocTypes.FUNCLOC, cur);
                if (p.isEmpty()) { errors.add("Higher-level location " + cur + " does not exist."); break; }
                if (depth == 1 && !java.util.Objects.equals(Data.str(p.get().data(), "plant"), Data.str(d.data(), "plant"))) errors.add("Higher-level location " + cur + " is in plant " + Data.str(p.get().data(), "plant") + ", this one in " + Data.str(d.data(), "plant") + ".");
                cur = Data.str(p.get().data(), "parent");
            }
        }
        String cc = Data.str(d.data(), "costCentre");
        if (cc != null && cc.isBlank()) errors.add("Cost centre must not be blank.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** The location tree of a plant with the equipment installed at each node (equipment without a location is listed apart). */
    public Map<String, Object> tree(String plant) {
        List<Doc> locs = new ArrayList<>(store().list(RecordStore.Query.of(PmDocTypes.FUNCLOC).limit(100000)).stream().filter(l -> plant == null || plant.equals(Data.str(l.data(), "plant"))).toList());
        locs.sort(Comparator.comparing(Doc::number));
        Map<String, List<Doc>> byParent = new LinkedHashMap<>();
        for (Doc l : locs) byParent.computeIfAbsent(String.valueOf(Data.str(l.data(), "parent")), k -> new ArrayList<>()).add(l);
        Map<String, List<Doc>> equipAt = new LinkedHashMap<>();
        List<Doc> loose = new ArrayList<>();
        for (Doc e : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).limit(100000))) {
            if (plant != null && !plant.equals(Data.str(e.data(), "plant"))) continue;
            String at = Data.str(e.data(), "functionalLocation");
            if (at == null) loose.add(e); else equipAt.computeIfAbsent(at, k -> new ArrayList<>()).add(e);
        }
        Set<String> known = new HashSet<>(); for (Doc l : locs) known.add(l.number());
        List<Object> roots = new ArrayList<>();
        for (Doc l : locs) if (Data.str(l.data(), "parent") == null || !known.contains(Data.str(l.data(), "parent"))) roots.add(node(l, byParent, equipAt, 0));
        List<Object> unassigned = new ArrayList<>();
        for (Doc e : loose) unassigned.add(equip(e));
        return Data.mapOf("plant", plant, "locations", roots, "equipmentWithoutLocation", unassigned, "locationCount", (long) locs.size());
    }

    private Map<String, Object> node(Doc l, Map<String, List<Doc>> byParent, Map<String, List<Doc>> equipAt, int depth) {
        List<Object> kids = new ArrayList<>(), eq = new ArrayList<>();
        if (depth < MAX_DEPTH) for (Doc c : byParent.getOrDefault(l.number(), List.of())) kids.add(node(c, byParent, equipAt, depth + 1));
        for (Doc e : equipAt.getOrDefault(l.number(), List.of())) eq.add(equip(e));
        return Data.mapOf("number", l.number(), "name", Data.str(l.data(), "name"), "category", Data.str(l.data(), "category"), "status", l.status(), "children", kids, "equipment", eq);
    }

    private Map<String, Object> equip(Doc e) { return Data.mapOf("number", e.number(), "name", Data.str(e.data(), "name"), "category", Data.str(e.data(), "category"), "status", e.status()); }

    /** Path from the top of the hierarchy to a location, for display: "Site A / Hall 2 / Line 3". */
    public String path(String number) {
        List<String> parts = new ArrayList<>();
        String cur = number;
        for (int i = 0; cur != null && i <= MAX_DEPTH; i++) {
            Optional<Doc> d = store().find(PmDocTypes.FUNCLOC, cur);
            if (d.isEmpty()) break;
            parts.add(0, Data.str(d.get().data(), "name"));
            cur = Data.str(d.get().data(), "parent");
        }
        return String.join(" / ", parts);
    }
}
