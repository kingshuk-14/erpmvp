package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * PS-062 cross-entity cost recharge: project labour (approved hours at the grade cost rate, from {@link LabourCostService}) done by employees whose home company is not the project's company is grouped by provider company
 * and proposed as intercompany recharge drafts (CO-072, kind CO_IC_RECHARGE) on the agreement between the two companies. An employee whose home company is unknown is listed and never recharged; a provider company with no
 * agreement is listed as such. A draft is made once per project, period and provider (source key); posting is the CO-072 post transition with its own approval.
 */
@Service
public class PsCrossRechargeService {
    private final LabourCostService labour;
    private final EmployeeDirectory employees;
    private final RecordStores stores;
    private final ConfigApi config;
    private final DocEngine engine;

    public PsCrossRechargeService(LabourCostService labour, EmployeeDirectory employees, RecordStores stores, ConfigApi config, @Lazy DocEngine engine) {
        this.labour = labour; this.employees = employees; this.stores = stores; this.config = config; this.engine = engine;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> report(String project, LocalDate from, LocalDate to) {
        Map<String, Object> pv = labour.preview(project, from, to);
        Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.Invalid("Project " + project + " does not exist."));
        Map<String, long[]> byCompany = new TreeMap<>();   // [hoursMilli, cost]
        Map<String, List<String>> people = new TreeMap<>();
        Map<String, long[]> unknownBy = new TreeMap<>();
        long unrated = 0;
        for (Map<String, Object> l : (List<Map<String, Object>>) pv.get("lines")) {
            String st = Data.str(l, "status");
            if (!"BOOKABLE".equals(st) && !"BOOKED".equals(st)) { if ("NO_GRADE".equals(st) || "NO_RATE".equals(st)) unrated += Data.lng(l, "hoursMilli"); continue; }
            String emp = Data.str(l, "employee");
            var e = employees.find(emp).orElse(null);
            if (e == null || e.companyCode() == null || e.companyCode().isBlank()) { { long[] u = unknownBy.computeIfAbsent(emp, k -> new long[2]); u[0] += Data.lng(l, "hoursMilli"); u[1] += Data.lng(l, "cost"); } continue; }
            if (e.companyCode().equals(prj.companyCode())) continue;
            long[] t = byCompany.computeIfAbsent(e.companyCode(), k -> new long[2]);
            t[0] += Data.lng(l, "hoursMilli"); t[1] += Data.lng(l, "cost");
            people.computeIfAbsent(e.companyCode(), k -> new ArrayList<>());
            if (!people.get(e.companyCode()).contains(emp)) people.get(e.companyCode()).add(emp);
        }
        List<Object> unknown = new ArrayList<>();
        for (var u : unknownBy.entrySet()) unknown.add(Data.mapOf("employee", u.getKey(), "hoursMilli", u.getValue()[0], "cost", u.getValue()[1]));
        List<Object> rows = new ArrayList<>();
        for (var en : byCompany.entrySet()) {
            Doc ag = agreement(en.getKey(), prj.companyCode());
            rows.add(Data.mapOf("providerCompany", en.getKey(), "receiverCompany", prj.companyCode(), "hoursMilli", en.getValue()[0], "cost", en.getValue()[1], "employees", people.get(en.getKey()), "agreement", ag == null ? "" : ag.number(),
                    "status", ag == null ? "NO_AGREEMENT" : "READY", "draft", existing(sourceKey(project, from, to, en.getKey())).map(Doc::number).orElse("")));
        }
        return Data.mapOf("project", project, "company", prj.companyCode(), "currency", prj.currency(), "from", from == null ? "" : from.toString(), "to", to == null ? "" : to.toString(), "enabled", config.bool(PsW3.CFG_CROSS_RECHARGE, prj.companyCode()),
                "rows", rows, "unknownHomeCompany", unknown, "unratedHoursMilli", unrated, "note", "Labour by employees of other company codes at the grade cost rate. Nothing is recharged without an agreement; an employee without a known home company is never guessed.");
    }

    private static String sourceKey(String project, LocalDate from, LocalDate to, String provider) { return "PS62:" + project + ":" + from + ":" + to + ":" + provider; }

    private Doc agreement(String provider, String receiver) {
        for (Doc a : stores.of("co").list(RecordStore.Query.of("ref.CO_IC_AGREEMENT").status("ACTIVE").limit(5000)))
            if (provider.equals(Data.str(a.data(), "providerCompany")) && receiver.equals(Data.str(a.data(), "receiverCompany"))) return a;
        return null;
    }

    private java.util.Optional<Doc> existing(String key) {
        return stores.of("co").list(RecordStore.Query.of("CO_IC_RECHARGE").data("sourceKey", key).limit(20)).stream().filter(d -> !"REVERSED".equals(d.status())).findFirst();
    }

    /** Creates one draft recharge per provider company that has an agreement and no draft for this project and period yet. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> draft(String project, LocalDate from, LocalDate to, String postingDate, Principal by) {
        if (from == null || to == null) throw new PlatformException.Invalid("Give the period (from and to): a recharge is made once per project and period.");
        Map<String, Object> rep = report(project, from, to);
        if (!Boolean.TRUE.equals(rep.get("enabled"))) throw new PlatformException.Conflict("Cross-entity recharge is switched off (" + PsW3.CFG_CROSS_RECHARGE + ").");
        List<Object> made = new ArrayList<>(), skipped = new ArrayList<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) rep.get("rows")) {
            String provider = Data.str(r, "providerCompany"), key = sourceKey(project, from, to, provider);
            if ("NO_AGREEMENT".equals(Data.str(r, "status"))) { skipped.add(Data.mapOf("providerCompany", provider, "reason", "No intercompany agreement from " + provider + " to " + rep.get("company"))); continue; }
            if (existing(key).isPresent()) { skipped.add(Data.mapOf("providerCompany", provider, "reason", "Already proposed as " + existing(key).get().number())); continue; }
            if (Data.lng(r, "cost") <= 0) { skipped.add(Data.mapOf("providerCompany", provider, "reason", "Nothing to recharge")); continue; }
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("companyCode", provider); h.put("agreement", Data.str(r, "agreement")); h.put("postingDate", postingDate == null ? to.toString() : postingDate); h.put("currency", Data.str(rep, "currency")); h.put("cost", Data.lng(r, "cost"));
            h.put("basis", "Project " + project + " labour " + from + " to " + to + ", " + Data.lng(r, "hoursMilli") / 1000.0 + " hours"); h.put("sourceKey", key);
            made.add(Data.mapOf("providerCompany", provider, "recharge", engine.create("co", "CO_IC_RECHARGE", h, List.of(), by).number()));
        }
        return Data.mapOf("project", project, "created", made, "skipped", skipped);
    }
}
