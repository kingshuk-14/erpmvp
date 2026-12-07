package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Flexible hierarchies (CO-001): any number of cost-centre or profit-centre hierarchies (standard hierarchy, regional view, responsibility view) over the same actuals. A hierarchy is a tree of
 * nodes; leaves are cost centres or profit centres, each at most once per hierarchy. The roll-up sums the actuals of the leaves under each node; actuals of centres that are not in the hierarchy are
 * reported on their own line so the total always equals the actuals report.
 */
@Service
public class HierarchyService {
    private final RecordStores stores;
    private final CostingService costing;
    private final OrgDirectory org;

    public HierarchyService(RecordStores stores, CostingService costing, OrgDirectory org) { this.stores = stores; this.costing = costing; this.org = org; }

    public Doc beforeSave(Doc d) {
        boolean cost = "COST_CENTRE".equals(Data.str(d.data(), "hierarchyKind"));
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("Add at least one node.");
        Map<String, String> parent = new LinkedHashMap<>();
        Set<String> members = new HashSet<>();
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            String node = Data.str(l, "node");
            if (parent.containsKey(node)) errors.add("Line " + i + ": node " + node + " appears twice.");
            parent.put(node, Data.str(l, "parent") == null ? "" : Data.str(l, "parent"));
            String m = Data.str(l, "member");
            if (m != null) {
                if (!members.add(m)) errors.add("Line " + i + ": " + m + " is already at another node of this hierarchy.");
                if (cost && !org.costCentreExists(m)) errors.add("Line " + i + ": cost centre " + m + " does not exist.");
            }
        }
        for (Map.Entry<String, String> e : parent.entrySet()) {
            if (!e.getValue().isEmpty() && !parent.containsKey(e.getValue())) errors.add("Node " + e.getKey() + ": parent " + e.getValue() + " is not a node of this hierarchy.");
            String p = e.getValue(); int guard = 0;
            while (!p.isEmpty() && guard++ <= parent.size()) { if (p.equals(e.getKey())) { errors.add("Node " + e.getKey() + " is its own ancestor."); break; } p = parent.getOrDefault(p, ""); }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors.stream().distinct().toList());
        return d;
    }

    /** Actuals rolled up the hierarchy; amounts are the company currency. Credits (allocations out) are negative, as in the actuals report. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> rollup(Doc hier, String company, LocalDate from, LocalDate to) {
        boolean cost = "COST_CENTRE".equals(Data.str(hier.data(), "hierarchyKind"));
        Map<String, Object> act = costing.actuals(company, from, to, null);
        Map<String, Long> leaf = new HashMap<>();
        for (Object o : (List<Object>) act.get(cost ? "byCostCentre" : "byProfitCentre")) { Map<String, Object> r = (Map<String, Object>) o; leaf.put(Data.str(r, cost ? "costCentre" : "profitCentre"), Data.lng(r, "amount")); }
        List<Map<String, Object>> lines = Data.lines(hier.data());
        Map<String, Long> own = new LinkedHashMap<>();
        Set<String> placed = new HashSet<>();
        for (Map<String, Object> l : lines) {
            String m = Data.str(l, "member");
            own.put(Data.str(l, "node"), m == null ? 0L : leaf.getOrDefault(m, 0L));
            if (m != null) placed.add(m);
        }
        Map<String, Long> total = new LinkedHashMap<>(own);
        Map<String, String> parent = new HashMap<>();
        for (Map<String, Object> l : lines) parent.put(Data.str(l, "node"), Data.str(l, "parent") == null ? "" : Data.str(l, "parent"));
        for (Map<String, Object> l : lines) {
            String p = parent.get(Data.str(l, "node")); int guard = 0;
            long v = own.get(Data.str(l, "node"));
            while (!p.isEmpty() && guard++ <= lines.size()) { total.merge(p, v, Long::sum); p = parent.getOrDefault(p, ""); }
        }
        List<Object> rows = new ArrayList<>();
        for (Map<String, Object> l : lines) rows.add(Data.mapOf("node", Data.str(l, "node"), "name", Data.str(l, "name"), "parent", parent.get(Data.str(l, "node")), "member", Data.str(l, "member") == null ? "" : Data.str(l, "member"), "own", own.get(Data.str(l, "node")), "total", total.get(Data.str(l, "node"))));
        long unassigned = 0;
        List<Object> missing = new ArrayList<>();
        for (Map.Entry<String, Long> e : leaf.entrySet()) if (!placed.contains(e.getKey())) { unassigned += e.getValue(); missing.add(Data.mapOf("member", e.getKey(), "amount", e.getValue())); }
        long inTree = 0;
        for (Map<String, Object> l : lines) if (parent.get(Data.str(l, "node")).isEmpty()) inTree += total.get(Data.str(l, "node"));
        return Data.mapOf("hierarchy", hier.number(), "name", Data.str(hier.data(), "name"), "kind", Data.str(hier.data(), "hierarchyKind"), "company", company, "rows", rows, "notInHierarchy", missing, "notInHierarchyTotal", unassigned, "hierarchyTotal", inTree, "total", inTree + unassigned);
    }
}
