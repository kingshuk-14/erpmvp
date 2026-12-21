package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsRevenue;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Rules of the service billing plan (A-1301): milestone, periodic and time-and-material plans. A plan names what may be billed; billing runs do the billing. */
@Service
public class ServicePlanService {
    private final RecordStores stores;

    public ServicePlanService(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("ps"); }

    Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElse(null);
        if (prj == null) throw new PlatformException.Invalid("Project " + Data.str(d.data(), "project") + " does not exist.");
        if (!prj.companyCode().equals(d.companyCode())) errors.add("The project belongs to company " + prj.companyCode() + ".");
        if (Data.str(prj.data(), "customer") == null) errors.add("The project has no customer to invoice; set the customer on the project.");
        String mode = Data.str(d.data(), "mode");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (!"TM".equals(mode) && lines.isEmpty()) errors.add("A " + mode + " plan needs at least one line.");
        if ("TM".equals(mode) && !lines.isEmpty()) errors.add("A time and material plan bills hours; it has no lines.");
        if (!"TM".equals(mode) && d.data().get("capNet") != null) errors.add("A not-to-exceed amount applies to time and material only.");
        String from = Data.str(d.data(), "validFrom"), to = Data.str(d.data(), "validTo");
        if (to != null && LocalDate.parse(to).isBefore(LocalDate.parse(from))) errors.add("Valid to is before valid from.");
        int n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            if (Data.lng(l, "amount") <= 0) errors.add("Line " + n + ": the amount must be greater than zero.");
            if ("PERIODIC".equals(mode) && Data.str(l, "dueDate") == null) errors.add("Line " + n + ": a periodic line needs its date.");
            if (Data.str(l, "wbs") != null && Data.lines(prj.data()).stream().noneMatch(w -> Data.str(l, "wbs").equals(Data.str(w, "wbs")) && Data.bool(w, "leaf"))) errors.add("Line " + n + ": " + Data.str(l, "wbs") + " is not a leaf WBS element of the project.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("customer", Data.str(prj.data(), "customer")); m.put("currency", prj.currency());
        return d.withData(m).withCurrency(prj.currency()).withPartner(Data.str(prj.data(), "customer"));
    }

    Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "activate" -> {
                if ("TM".equals(Data.str(d.data(), "mode"))) for (Doc o : store().list(RecordStore.Query.of(PsRevenue.SVCPLAN).data("project", Data.str(d.data(), "project")).status("ACTIVE").limit(1000)))
                    if ("TM".equals(Data.str(o.data(), "mode")) && !o.number().equals(d.number())) throw new PlatformException.Invalid("Project " + Data.str(d.data(), "project") + " already has the active time and material plan " + o.number() + ".");
                return d;
            }
            case "achieve" -> {
                if (!"MILESTONE".equals(Data.str(d.data(), "mode"))) throw new PlatformException.Invalid("Only a milestone plan has milestones.");
                List<Map<String, Object>> lines = Data.lines(d.data());
                Map<String, Object> l = lines.stream().filter(x -> Data.lng(x, "lineNo") == Data.lng(p, "line")).findFirst().orElseThrow(() -> new PlatformException.Invalid("The plan has no line " + Data.lng(p, "line") + "."));
                if (Boolean.TRUE.equals(l.get("achieved"))) throw new PlatformException.Invalid("Line " + Data.lng(l, "lineNo") + " is already achieved.");
                l.put("achieved", true); l.put("achievedOn", Data.str(p, "on")); l.put("evidence", Data.str(p, "evidence")); l.put("achievedBy", by.username());
                Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines);
                return d.withData(m);
            }
            default -> { return d; }
        }
    }
}
