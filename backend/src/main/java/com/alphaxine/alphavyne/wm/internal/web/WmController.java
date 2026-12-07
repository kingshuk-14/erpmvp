package com.alphaxine.alphavyne.wm.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.wm.api.WmPermissions;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/wm")
public class WmController {
    public record PickRequest(String plant, String storageLocation, String material, Object qty, String reference) {}

    private final WarehouseService wm;

    public WmController(WarehouseService wm) { this.wm = wm; }

    private static long qty(Object q) {
        try { return Qty.milli(q); } catch (IllegalArgumentException e) { throw new PlatformException.Invalid("Quantity must be a number with at most 3 decimals."); }
    }

    private static void plant(Principal p, String plant) {
        if (plant == null || plant.isBlank()) throw new PlatformException.Invalid("Plant is required.");
        if (!p.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
    }

    /** Stock per storage bin with open-task reservations; rows of plants outside the caller's scope are left out. */
    @GetMapping("/bin-stock")
    @RequirePermission(WmPermissions.BINSTOCK_READ)
    public List<WarehouseService.BinStockRow> binStock(@RequestParam(name = "plant", required = false) String plant, @RequestParam(name = "storageLocation", required = false) String sloc,
                                                       @RequestParam(name = "material", required = false) String material) {
        Principal p = CurrentUser.require();
        return wm.binStock(blank(plant), blank(sloc), blank(material)).stream().filter(r -> p.canAccess(Principal.SCOPE_PLANT, r.plant())).toList();
    }

    @GetMapping("/putaway-suggestion")
    @RequirePermission(WmPermissions.BINSTOCK_READ)
    public Map<String, Object> suggestion(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc, @RequestParam(name = "material") String material,
                                          @RequestParam(name = "qty") String qty) {
        plant(CurrentUser.require(), plant);
        return wm.suggestPutaway(plant, sloc, material, qty(qty)).map(s -> Map.<String, Object>of("bin", s.bin(), "strategy", s.strategy(), "reason", s.reason()))
                .orElse(Map.of("bin", "", "reason", "No bin of this storage location can take the quantity."));
    }

    /** How a quantity would be put away: one bin, or split over several when none can take it all. */
    @GetMapping("/putaway-plan")
    @RequirePermission(WmPermissions.BINSTOCK_READ)
    public List<WarehouseService.PutawayLine> putawayPlan(@RequestParam(name = "plant") String plant, @RequestParam(name = "storageLocation") String sloc, @RequestParam(name = "material") String material,
                                                          @RequestParam(name = "qty") String qty) {
        plant(CurrentUser.require(), plant);
        return wm.planPutaway(plant, sloc, material, qty(qty));
    }

    @PostMapping("/pick-plan")
    @RequirePermission(WmPermissions.PICK_PLAN)
    public List<WarehouseService.PickLine> plan(@RequestBody PickRequest r) {
        plant(CurrentUser.require(), r.plant());
        return wm.planPick(r.plant(), r.storageLocation(), r.material(), qty(r.qty()));
    }

    @PostMapping("/pick")
    @RequirePermission(WmPermissions.PICK_PLAN)
    @ResponseStatus(HttpStatus.CREATED)
    public List<Doc> pick(@RequestBody PickRequest r) {
        Principal p = CurrentUser.require();
        plant(p, r.plant());
        if (!p.has("wm.task.create")) throw new PlatformException.Forbidden("Your roles do not include wm.task.create.");
        return wm.createPickTasks(r.plant(), r.storageLocation(), r.material(), qty(r.qty()), r.reference(), p);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }
}
