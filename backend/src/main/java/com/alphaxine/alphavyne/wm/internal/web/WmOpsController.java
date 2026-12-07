package com.alphaxine.alphavyne.wm.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.wm.api.RfidReaderAdapter;
import com.alphaxine.alphavyne.wm.api.WmPermissions;
import com.alphaxine.alphavyne.wm.internal.service.InventoryInsightService;
import com.alphaxine.alphavyne.wm.internal.service.ScanCore;
import com.alphaxine.alphavyne.wm.internal.service.ScanService;
import com.alphaxine.alphavyne.wm.internal.service.SlottingService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Scanning (barcode, RFID), cycle-count due list, slotting, live visibility and replenishment (WM-002 to WM-005). Plants outside the caller's scope are refused or left out. */
@RestController
@RequestMapping("/api/wm/ops")
public class WmOpsController {
    public record ScansBody(List<ScanService.Event> events) {}

    public record RfidReadBody(String reader, String zone, List<RfidReaderAdapter.Simulated> simulated) {}

    public record RefillBody(String plant, String storageLocation) {}

    public record SlotBody(String plant, String storageLocation, List<String> materials) {}

    public record RequisitionBody(String plant, String storageLocation, String companyCode) {}

    private final ScanCore core;
    private final ScanService scans;
    private final SlottingService slotting;
    private final InventoryInsightService insight;
    private final com.alphaxine.alphavyne.wm.internal.service.CrossDockService xdock;
    private final com.alphaxine.alphavyne.wm.internal.service.ReplenishmentRequisitionService requisitions;

    public WmOpsController(ScanCore core, ScanService scans, SlottingService slotting, InventoryInsightService insight, com.alphaxine.alphavyne.wm.internal.service.CrossDockService xdock, com.alphaxine.alphavyne.wm.internal.service.ReplenishmentRequisitionService requisitions) {
        this.core = core; this.scans = scans; this.slotting = slotting; this.insight = insight; this.xdock = xdock; this.requisitions = requisitions;
    }

    private static void plant(Principal p, String plant) {
        if (plant == null || plant.isBlank()) throw new PlatformException.Invalid("Plant is required.");
        if (!p.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }

    @GetMapping("/resolve")
    @RequirePermission(WmPermissions.SCAN_SUBMIT)
    public ScanCore.Item resolve(@RequestParam(name = "code") String code) { return core.resolve(code); }

    @PostMapping("/sessions/{number}/scans")
    @RequirePermission(WmPermissions.SCAN_SUBMIT)
    public List<Map<String, Object>> submit(@PathVariable("number") String number, @RequestBody ScansBody body) { return scans.submit(number, body.events(), CurrentUser.require()); }

    @PostMapping("/rfid/read")
    @RequirePermission(WmPermissions.RFID_INGEST)
    public List<RfidReaderAdapter.Read> rfidRead(@RequestBody RfidReadBody b) { return scans.readRfid(b.reader(), b.zone(), b.simulated()); }

    @GetMapping("/count-due")
    @RequirePermission(WmPermissions.SCAN_SUBMIT)
    public List<Map<String, Object>> countDue(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc) {
        plant(CurrentUser.require(), plant);
        return core.dueBins(plant, sloc);
    }

    @GetMapping("/slotting")
    @RequirePermission(WmPermissions.SLOTTING_READ)
    public SlottingService.Result slotting(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc) {
        plant(CurrentUser.require(), plant);
        return slotting.recommend(plant, sloc);
    }

    @GetMapping("/visibility")
    @RequirePermission(WmPermissions.VISIBILITY_READ)
    public InventoryInsightService.Visibility visibility(@RequestParam(name = "plant", required = false) String plant, @RequestParam(name = "storageLocation", required = false) String sloc,
                                                         @RequestParam(name = "material", required = false) String material) {
        Principal p = CurrentUser.require();
        return insight.visibility(blank(plant), blank(sloc), blank(material), x -> p.canAccess(Principal.SCOPE_PLANT, x));
    }

    @GetMapping("/replenishment")
    @RequirePermission(WmPermissions.REPLEN_READ)
    public InventoryInsightService.Replenishment replenishment(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc) {
        plant(CurrentUser.require(), plant);
        return insight.replenishment(plant, sloc);
    }

    @PostMapping("/replenishment/tasks")
    @RequirePermission(WmPermissions.REPLEN_READ)
    @ResponseStatus(HttpStatus.CREATED)
    public List<Doc> refill(@RequestBody RefillBody b) {
        Principal p = CurrentUser.require();
        plant(p, b.plant());
        if (!p.has("wm.task.create")) throw new PlatformException.Forbidden("Your roles do not include wm.task.create.");
        return insight.createRefillTasks(b.plant(), b.storageLocation(), p);
    }

    @PostMapping("/slotting/execute")
    @RequirePermission(WmPermissions.SLOTTING_READ)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> slottingExecute(@RequestBody SlotBody b) {
        Principal p = CurrentUser.require();
        plant(p, b.plant());
        if (!p.has("wm.task.create")) throw new PlatformException.Forbidden("Your roles do not include wm.task.create.");
        return slotting.execute(b.plant(), b.storageLocation(), b.materials(), p);
    }

    @GetMapping("/crossdock/candidates")
    @RequirePermission(WmPermissions.SLOTTING_READ)
    public List<Map<String, Object>> crossDockCandidates(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc) {
        plant(CurrentUser.require(), plant);
        return xdock.candidates(plant, sloc);
    }

    @GetMapping("/crossdock/dwell")
    @RequirePermission(WmPermissions.SLOTTING_READ)
    public Map<String, Object> crossDockDwell(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc) {
        plant(CurrentUser.require(), plant);
        return xdock.dwell(plant, sloc);
    }

    @GetMapping("/replenishment/requisition")
    @RequirePermission(WmPermissions.REPLEN_READ)
    public List<Map<String, Object>> requisitionPreview(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc) {
        Principal p = CurrentUser.require();
        plant(p, plant);
        return requisitions.preview(plant, sloc, p);
    }

    @PostMapping("/replenishment/requisition")
    @RequirePermission(WmPermissions.REPLEN_READ)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc requisition(@RequestBody RequisitionBody b) {
        Principal p = CurrentUser.require();
        plant(p, b.plant());
        return requisitions.create(b.plant(), b.storageLocation(), b.companyCode(), p);
    }
}
