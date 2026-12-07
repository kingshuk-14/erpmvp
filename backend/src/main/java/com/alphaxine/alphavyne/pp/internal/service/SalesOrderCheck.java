package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import com.alphaxine.alphavyne.sd.api.SalesApi;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * PP-002: a made-to-order, engineered-to-order or configured-to-order production order must be made for a real, open sales-order line of that product in that plant.
 * Asked of Sales through its public API as the user (so a sales order the user may not read counts as not found). It is a separate bean from the document hooks because Sales
 * depends on the document engine, which depends on the hooks; the check therefore runs at the HTTP boundary, before the document is created or changed.
 */
@Service
public class SalesOrderCheck {
    private final SalesApi sales;
    private final ConfigApi config;

    public SalesOrderCheck(SalesApi sales, ConfigApi config) { this.sales = sales; this.config = config; }

    public void validate(Map<String, Object> header, Principal by) {
        if (header == null || !config.bool(PpModuleConfig.Keys.VALIDATE_SO, null)) return;
        String mode = Data.str(header, "mode"), so = Data.str(header, "salesOrder"), plant = Data.str(header, "plant"), material = Data.str(header, "material");
        if (mode == null || "MTS".equals(mode) || so == null || "REWORK".equals(Data.str(header, "orderType")) || plant == null || material == null) return;
        if (!sales.hasOpenOrder(so, plant, by)) throw new PlatformException.Invalid("Sales order " + so + " has no open line in plant " + plant + " (or you may not read it).");
        if (sales.openLine(so, material, plant, by).isEmpty()) throw new PlatformException.Invalid("Sales order " + so + " has no open line for product " + material + " in plant " + plant + ".");
    }
}
