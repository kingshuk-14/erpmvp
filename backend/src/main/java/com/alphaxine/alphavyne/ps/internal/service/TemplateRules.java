package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Validation of a project template (PS-001): a WBS tree with budget shares and an activity list whose links, WBS references and predecessors are consistent. No engine access (the document hook uses it). */
@Service
public class TemplateRules {
    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = Data.lines(d.data());
        Map<String, Map<String, Object>> wbs = new LinkedHashMap<>(), acts = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) {
            String id = Data.str(l, "id"), kind = Data.str(l, "kind");
            if ("WBS".equals(kind) && wbs.put(id, l) != null) errors.add("WBS element " + id + " appears twice.");
            if ("ACTIVITY".equals(kind) && acts.put(id, l) != null) errors.add("Activity " + id + " appears twice.");
            if (l.get("length") != null && Data.lng(l, "length") < 0) errors.add(id + ": the length must not be negative.");
            if (l.get("startOffset") != null && Data.lng(l, "startOffset") < 0) errors.add(id + ": the start offset must not be negative.");
        }
        if (wbs.isEmpty()) errors.add("A template needs at least one WBS element.");
        Set<String> parents = new HashSet<>();
        for (Map<String, Object> l : wbs.values()) {
            String p = Data.str(l, "parent");
            if (p == null) continue;
            parents.add(p);
            if (!wbs.containsKey(p)) errors.add("WBS element " + Data.str(l, "id") + ": parent " + p + " is not in the template.");
            String cur = p; int guard = 0;
            while (cur != null && wbs.containsKey(cur) && guard++ < 50) { if (cur.equals(Data.str(l, "id"))) { errors.add("WBS element " + cur + " is its own ancestor."); break; } cur = Data.str(wbs.get(cur), "parent"); }
        }
        long bp = 0;
        for (Map<String, Object> l : wbs.values()) {
            boolean leaf = !parents.contains(Data.str(l, "id"));
            long share = l.get("budgetBp") == null ? 0 : Data.lng(l, "budgetBp");
            if (share < 0) errors.add("WBS element " + Data.str(l, "id") + ": the budget share must not be negative.");
            if (!leaf && share != 0) errors.add("WBS element " + Data.str(l, "id") + " has children: give the budget share to the leaf elements.");
            if (leaf) bp += share;
        }
        if (bp > 10_000) errors.add("The budget shares of the leaf elements add up to " + bp + " basis points; at most 10000.");
        for (Map<String, Object> a : acts.values()) {
            String w = Data.str(a, "wbs");
            if (w != null && (!wbs.containsKey(w) || parents.contains(w))) errors.add("Activity " + Data.str(a, "id") + ": WBS element " + w + " must be a leaf of the template.");
            if (a.get("length") == null) errors.add("Activity " + Data.str(a, "id") + ": give the duration in working days (0 for a milestone).");
            List<String> perr = new ArrayList<>();
            for (NetworkService.PredRef r : NetworkService.parsePreds(Data.str(a, "preds"), perr)) if (!acts.containsKey(r.id())) errors.add("Activity " + Data.str(a, "id") + ": predecessor " + r.id() + " is not an activity of the template.");
            errors.addAll(perr.stream().map(x -> "Activity " + Data.str(a, "id") + ": " + x).toList());
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }
}
