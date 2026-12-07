package com.alphaxine.alphavyne.wm.internal.config;

import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmPermissions;
import com.alphaxine.alphavyne.wm.internal.service.WarehouseService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tool wm.get_bin_stock: where a material is stored, per bin (read-only, plants within the caller's scope). */
@Component
public class WmAiTools implements AiTool {
    private final WarehouseService wm;

    public WmAiTools(WarehouseService wm) { this.wm = wm; }

    @Override public String name() { return "wm.get_bin_stock"; }
    @Override public String description() { return "List the stock per storage bin (quantity, reserved by open tasks, available), optionally for one material or plant."; }
    @Override public String requiredPermission() { return WmPermissions.BINSTOCK_READ; }
    @Override public List<Param> parameters() { return List.of(new Param("material", "string", "Material number", false), new Param("plant", "string", "Plant", false)); }

    @Override
    public Object execute(Map<String, Object> args, Principal caller) {
        String material = args.get("material") instanceof String s && !s.isBlank() ? s.trim() : null;
        String plant = args.get("plant") instanceof String s && !s.isBlank() ? s.trim() : null;
        List<Object> rows = new ArrayList<>();
        long total = 0;
        for (WarehouseService.BinStockRow r : wm.binStock(plant, null, material)) {
            if (!caller.canAccess(Principal.SCOPE_PLANT, r.plant())) continue;
            if (rows.size() < 25) rows.add(Map.of("plant", r.plant(), "storageLocation", r.storageLocation(), "bin", r.bin(), "role", String.valueOf(r.role()), "material", r.material(),
                    "quantity", Qty.text(r.qtyMilli()), "available", Qty.text(r.availableMilli())));
            total += r.qtyMilli();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bins", (long) rows.size()); out.put("totalQuantity", Qty.text(total)); out.put("rows", rows);
        return out;
    }
}
