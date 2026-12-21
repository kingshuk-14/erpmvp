package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW1;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Wave 1 Project System reads: PS-048 the contract backlog of projects and PS-049 the resource finder. Read only. */
@Service
public class PsW1Reports {
    private final RecordStores stores;
    private final ProjectBillingApi billing;

    public PsW1Reports(RecordStores stores, ProjectBillingApi billing) { this.stores = stores; this.billing = billing; }

    /**
     * Per project with a customer contract (active or closed) or, failing that, billing plan: the contract value, the net billed so far (posted project invoices, cancelled ones excluded) and what is left to bill.
     * A project without either is not listed. Access to the project follows the document engine in the controller (the caller passes only projects it may see).
     */
    public Map<String, Object> backlog(String company, java.util.function.Predicate<Doc> visible) {
        RecordStore ps = stores.of("ps");
        Map<String, Long> value = new LinkedHashMap<>();
        Map<String, String> source = new LinkedHashMap<>();
        for (Doc c : ps.list(RecordStore.Query.of(PsW1.CONTRACT).company(company).limit(20000))) {
            if ("DRAFT".equals(c.status())) continue;
            String p = Data.str(c.data(), "project");
            value.merge(p, Data.lng(c.data(), "contractValue"), Long::sum); source.put(p, "CONTRACT");
        }
        for (Doc b : ps.list(RecordStore.Query.of(PsDocTypes.BILLPLAN).status("ACTIVE").limit(20000))) {
            String p = Data.str(b.data(), "project");
            if (source.containsKey(p)) continue;
            value.merge(p, Data.lng(b.data(), "contractValue"), Long::sum); source.put(p, "BILLING_PLAN");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long tv = 0, tb = 0;
        for (var e : value.entrySet()) {
            Doc prj = ps.find(PsDocTypes.PROJECT, e.getKey()).orElse(null);
            if (prj == null || !company.equals(prj.companyCode()) || !visible.test(prj)) continue;
            long billed = 0;
            for (ProjectBillingApi.Posted p : billing.posted(e.getKey())) billed += p.net();
            rows.add(Data.mapOf("project", e.getKey(), "name", Data.str(prj.data(), "name"), "customer", Data.str(prj.data(), "customer"), "currency", prj.currency(), "basis", source.get(e.getKey()), "contractValue", e.getValue(), "billed", billed,
                    "backlog", Math.max(0, e.getValue() - billed), "overBilled", billed > e.getValue()));
            tv += e.getValue(); tb += billed;
        }
        return Data.mapOf("companyCode", company, "rows", rows, "totalContractValue", tv, "totalBilled", tb, "note", "Totals add amounts of different currencies if projects differ in currency; read the rows. Billed is the net of the posted project invoices; the backlog is never below zero.");
    }

    /** PS-049: active resources that have every skill asked for (comma separated, case-insensitive), with the employee behind each and the capacity. */
    public Map<String, Object> resources(String skills) {
        List<String> want = new ArrayList<>();
        if (skills != null) for (String s : skills.split(",")) if (!s.isBlank()) want.add(s.trim().toLowerCase(Locale.ROOT));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc r : stores.of("ps").list(RecordStore.Query.of("ref." + PsDocTypes.RESOURCE).status("ACTIVE").limit(10000))) {
            List<String> has = new ArrayList<>();
            String sk = Data.str(r.data(), "skills");
            if (sk != null) for (String s : sk.split(",")) if (!s.isBlank()) has.add(s.trim().toLowerCase(Locale.ROOT));
            if (!has.containsAll(want)) continue;
            rows.add(Data.mapOf("resource", r.number(), "name", Data.str(r.data(), "name"), "employee", Data.str(r.data(), "employee"), "skills", sk, "capacityPerDay", Data.lng(r.data(), "capacityPerDay"), "site", Data.str(r.data(), "site")));
        }
        return Data.mapOf("skills", String.join(",", want), "rows", rows, "count", (long) rows.size());
    }
}
