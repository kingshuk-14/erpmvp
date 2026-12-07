package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** The account hierarchy itself (CRM-002): validation of a relationship and the walk up and down the tree. Uses only the record store (the document hook needs it, so it cannot depend on the document engine). */
@Service
public class AccountLinkRules {
    private final RecordStores stores;

    public AccountLinkRules(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("crm"); }

    public Doc linkBeforeSave(Doc d) {
        String parent = Data.str(d.data(), "parent"), child = Data.str(d.data(), "child");
        List<String> errors = new ArrayList<>();
        if (parent.equals(child)) errors.add("An account cannot be its own parent.");
        else {
            for (Doc l : activeLinks()) {
                if (l.number().equals(d.number())) continue;
                if (Data.str(l.data(), "child").equals(child)) errors.add("Account " + child + " already has the parent " + Data.str(l.data(), "parent") + " (" + l.number() + "); end that relationship first.");
            }
            Set<String> seen = new LinkedHashSet<>();
            String cursor = parent;
            while (cursor != null && seen.add(cursor)) {
                if (cursor.equals(child)) { errors.add("This would make " + child + " its own ancestor (a cycle)."); break; }
                cursor = parentOf(cursor, d.number());
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private List<Doc> activeLinks() { return store().list(RecordStore.Query.of(CrmDocTypes.ACCOUNT_LINK).status("ACTIVE").limit(100_000)); }

    private String parentOf(String child, String exceptLink) {
        for (Doc l : activeLinks()) if (!l.number().equals(exceptLink) && Data.str(l.data(), "child").equals(child)) return Data.str(l.data(), "parent");
        return null;
    }

    /** Ancestors from the nearest parent up to the root. */
    public List<String> ancestors(String account) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>(List.of(account));
        for (String p = parentOf(account, null); p != null && seen.add(p); p = parentOf(p, null)) out.add(p);
        return out;
    }

    /** The account and everything below it, depth first, with the depth and the relationship to the parent. */
    public List<Map<String, Object>> tree(String root) {
        Map<String, List<Doc>> kids = new LinkedHashMap<>();
        for (Doc l : activeLinks()) kids.computeIfAbsent(Data.str(l.data(), "parent"), k -> new ArrayList<>()).add(l);
        List<Map<String, Object>> out = new ArrayList<>();
        walk(root, "", 0, kids, new LinkedHashSet<>(), out);
        return out;
    }

    private void walk(String account, String relation, int depth, Map<String, List<Doc>> kids, Set<String> seen, List<Map<String, Object>> out) {
        if (!seen.add(account) || depth > 12) return;
        out.add(Data.mapOf("account", account, "depth", depth, "relation", relation));
        for (Doc l : kids.getOrDefault(account, List.of())) walk(Data.str(l.data(), "child"), Data.str(l.data(), "relation"), depth + 1, kids, seen, out);
    }

}
