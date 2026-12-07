package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.mm.api.CostObjectBooking;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Material issued to a production order through Materials (rather than the order's own issue action) counts as issued value of the order (MM-014, CO-007): it is added to the
 * order's issued value, so work in process, the receipt valuation and the settlement variance include it, and it is listed under the order's Materials issues. Materials posts such an issue
 * with the production event (work in process, not the consumption account), see {@code MovementService}, so the order's issued value and the ledger agree.
 */
@Component
public class ProductionOrderBooking implements CostObjectBooking {
    private final RecordStores stores;
    private final ProductionOrderCostObject check;

    public ProductionOrderBooking(RecordStores stores) { this.stores = stores; this.check = new ProductionOrderCostObject(stores); }

    @Override public String type() { return "PRODUCTION_ORDER"; }

    @Override public void precheck(String companyCode, String order, String wbs) { check.validate(order, companyCode); }

    @Override
    public void book(Booking b, Principal by) {
        check.validate(b.costObject(), b.companyCode());
        Doc d = stores.of("pp").findForUpdate(PpDocTypes.PRODORDER, b.costObject()).orElseThrow(() -> new PlatformException.Invalid("Production order " + b.costObject() + " does not exist."));
        if (!d.currency().equals(b.currency())) throw new PlatformException.Invalid("Currency " + b.currency() + " differs from the currency of production order " + d.number() + " (" + d.currency() + ").");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Object> log = new ArrayList<>(m.get("materialsIssues") instanceof List<?> x ? x : List.of());
        log.add(Data.mapOf("reference", b.reference(), "date", b.date().toString(), "value", b.value(), "by", by.username()));
        m.put("materialsIssues", log);
        m.put("issuedValue", Data.lng(d.data(), "issuedValue") + b.value());
        m.put("materialsIssuedValue", Data.lng(d.data(), "materialsIssuedValue") + b.value());
        stores.of("pp").update(d.withData(m));
    }
}
