package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Hand-offs inside Maintenance, run as the signed-in user: due plans to orders, notification to order. */
@Service
public class PmFlows {
    private final DocEngine engine;
    private final MaintenanceService service;
    private final InstrumentRegisterService instruments;

    private final com.alphaxine.alphavyne.platform.config.api.ConfigApi config;
    private final com.alphaxine.alphavyne.platform.common.records.RecordStores stores;

    public PmFlows(DocEngine engine, MaintenanceService service, InstrumentRegisterService instruments, com.alphaxine.alphavyne.platform.config.api.ConfigApi config, com.alphaxine.alphavyne.platform.common.records.RecordStores stores) {
        this.engine = engine; this.service = service; this.instruments = instruments; this.config = config; this.stores = stores;
    }

    private Map<String, Object> header(Doc eq, String type, String description, LocalDate planned, String storage) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("equipment", eq.number()); h.put("companyCode", Data.str(eq.data(), "companyCode")); h.put("plant", Data.str(eq.data(), "plant")); h.put("type", type); h.put("description", description); h.put("plannedDate", planned.toString());
        if (storage != null) h.put("storageLocation", storage);
        return h;
    }

    /**
     * Orders for every active plan that is due on the date or, with a horizon (request, else config pm.schedule.horizon_days), falls due within it, and has no open order. A plan with a
     * strategy gets the checklist and spares of the package due at its next call; the order is planned for the due date (moved to Monday when weekends are skipped). Returns the order numbers.
     */
    @Transactional
    public List<String> generateDue(LocalDate asOf, Integer horizonDays, Principal by) {
        long horizon = horizonDays != null ? Math.max(0, horizonDays) : service.planning().horizonDays();
        List<String> out = new ArrayList<>();
        for (Doc p : service.duePlans(asOf, horizon)) {
            Doc eq = engine.get("pm", PmDocTypes.EQUIPMENT, Data.str(p.data(), "equipment"), by);
            LocalDate due = service.planning().dueWithin(p, asOf, horizon).orElse(asOf);
            LocalDate planned = service.planning().adjust(due.isBefore(asOf) ? asOf : due);
            PmPlanning.Call call = service.planning().nextCall(p);
            String task = Data.str(p.data(), "description") + (call.packageName() == null ? "" : " - " + call.packageName());
            Map<String, Object> h = header(eq, "PREVENTIVE", task, planned, Data.str(p.data(), "storageLocation"));
            h.put("plan", p.number()); h.put("callNo", call.callNo());
            if (call.packageName() != null) h.put("maintPackage", call.packageName());
            if (call.checklist() != null) h.put("checklist", call.checklist());
            Doc o = engine.create("pm", PmDocTypes.ORDER, h, call.spares(), by);
            engine.follow(p, PmDocTypes.ORDER, o.number(), Data.str(eq.data(), "companyCode"), by.username());
            out.add(o.number());
        }
        return out;
    }

    public List<String> generateDue(LocalDate asOf, Principal by) { return generateDue(asOf, null, by); }

    /** Equipment from a template (facility, fleet, plant): the template's attributes, plus its first maintenance plan when the template names a task. Returns the equipment and the plan. */
    @Transactional
    public Map<String, Object> equipmentFromTemplate(String template, Map<String, Object> header, Principal by) {
        Doc t = stores.of("pm").find("ref." + PmDocTypes.EQUIP_TEMPLATE, template).orElseThrow(() -> new PlatformException.Invalid("Equipment template " + template + " does not exist."));
        if (!"ACTIVE".equals(t.status())) throw new PlatformException.Invalid("Equipment template " + template + " is " + t.status() + ".");
        Map<String, Object> h = new LinkedHashMap<>();
        for (String k : List.of("category", "meterUnit", "jurisdiction", "calibrationRequired", "calibrationIntervalDays")) if (t.data().get(k) != null) h.put(k, t.data().get(k));
        h.putAll(header);
        String commissioned = Data.str(h, "commissioned"); h.remove("commissioned");
        h.put("template", template);
        Doc eq = engine.create("pm", PmDocTypes.EQUIPMENT, h, List.of(), by);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("equipment", eq.number());
        String task = Data.str(t.data(), "defaultTask");
        if (task != null) {
            Map<String, Object> ph = new LinkedHashMap<>();
            ph.put("equipment", eq.number()); ph.put("description", task);
            String kind = Data.str(t.data(), "defaultKind") == null ? "CALENDAR" : Data.str(t.data(), "defaultKind");
            ph.put("kind", kind);
            if (Data.str(t.data(), "strategy") != null) ph.put("strategy", Data.str(t.data(), "strategy"));
            else if ("CALENDAR".equals(kind)) ph.put("intervalDays", t.data().get("defaultIntervalDays")); else ph.put("intervalMeter", t.data().get("defaultIntervalMeter"));
            if ("CALENDAR".equals(kind)) ph.put("lastDoneDate", commissioned != null ? commissioned : LocalDate.now().toString());
            else ph.put("lastDoneMeter", Qty.of(0));
            out.put("plan", engine.create("pm", PmDocTypes.PLAN, ph, List.of(), by).number());
        }
        return out;
    }

    /** Opens a maintenance order for each of the given predictive alerts (notifications) whose level is listed in config pm.predictive.auto_order_levels, when pm.predictive.auto_order is on. */
    @Transactional
    public Map<String, Object> ordersFromAlerts(List<String> notifications, Principal by) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<String> orders = new ArrayList<>(), skipped = new ArrayList<>();
        out.put("orders", orders); out.put("notOrdered", skipped);
        if (!config.bool(PmModuleConfig.Keys.AUTO_ORDER, null)) return out;
        List<String> levels = config.stringList(PmModuleConfig.Keys.AUTO_ORDER_LEVELS, null);
        for (String n : notifications) {
            Doc nt = engine.get("pm", PmDocTypes.NOTIFICATION, n, by);
            String[] k = String.valueOf(Data.str(nt.data(), "alertKey")).split("\\|");
            if (k.length != 3 || !levels.contains(k[2])) { skipped.add(n); continue; }
            try { orders.add(orderFromNotification(n, null, by).number()); }
            catch (PlatformException e) { skipped.add(n + ": " + e.getMessage()); }
        }
        return out;
    }

    @Transactional
    public Doc orderFromNotification(String notification, String storageLocation, Principal by) {
        Doc n = engine.get("pm", PmDocTypes.NOTIFICATION, notification, by);
        if (!"OPEN".equals(n.status())) throw new PlatformException.Conflict("Notification " + n.number() + " is " + n.status() + ".");
        Doc eq = engine.get("pm", PmDocTypes.EQUIPMENT, Data.str(n.data(), "equipment"), by);
        Map<String, Object> h = header(eq, "BREAKDOWN".equals(Data.str(n.data(), "type")) ? "BREAKDOWN" : "CORRECTIVE", Data.str(n.data(), "description"), LocalDate.now(), storageLocation);
        h.put("notification", n.number());
        Doc o = engine.create("pm", PmDocTypes.ORDER, h, List.of(), by);
        engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "order", Map.of("order", o.number()), by);
        engine.follow(n, PmDocTypes.ORDER, o.number(), Data.str(eq.data(), "companyCode"), by.username());
        return o;
    }

    /** One calibration order for every active instrument that is overdue, due soon, never calibrated or locked out and has no calibration order open. Returns the order numbers. */
    @Transactional
    public List<String> calibrationOrders(LocalDate asOf, Principal by) {
        List<String> out = new ArrayList<>();
        for (var i : instruments.instruments()) {
            if (!List.of("OVERDUE", "DUE_SOON", "NOT_CALIBRATED", "LOCKED_OUT").contains(i.state())) continue;
            boolean open = engine.list("pm", PmDocTypes.ORDER, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.ORDER), by).stream()
                    .anyMatch(o -> "CALIBRATION".equals(Data.str(o.data(), "type")) && i.equipment().equals(Data.str(o.data(), "equipment")) && List.of("CREATED", "RELEASED").contains(o.status()));
            if (open) continue;
            Doc eq = engine.get("pm", PmDocTypes.EQUIPMENT, i.equipment(), by);
            Doc o = engine.create("pm", PmDocTypes.ORDER, header(eq, "CALIBRATION", "Calibrate " + i.name() + " (" + i.state().toLowerCase().replace('_', ' ') + (i.nextDue() == null ? "" : ", due " + i.nextDue()) + ")", i.nextDue() != null && i.nextDue().isAfter(asOf) ? i.nextDue() : asOf, null), List.of(), by);
            out.add(o.number());
        }
        return out;
    }
}
