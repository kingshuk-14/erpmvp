package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.mm.api.CostObjectBooking;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Spare parts issued to a maintenance order through Materials count as parts cost of the order (MM-014, CO-007), exactly as parts issued by the order itself: the value is added to the
 * order's parts value and booked as an actual (MAINTENANCE_SPARES) on the cost centre of the equipment, in the transaction of the goods issue. The ledger was posted by the issue.
 */
@Component
public class MaintenanceOrderBooking implements CostObjectBooking {
    public static final String COST_ELEMENT = "MAINTENANCE_SPARES";
    private final RecordStores stores;
    private final CostingApi costing;
    private final MaintenanceOrderCostObject check;

    public MaintenanceOrderBooking(RecordStores stores, CostingApi costing) { this.stores = stores; this.costing = costing; this.check = new MaintenanceOrderCostObject(stores); }

    @Override public String type() { return "MAINTENANCE_ORDER"; }

    @Override public void precheck(String companyCode, String order, String wbs) { check.validate(order, companyCode); }

    @Override
    public void book(Booking b, Principal by) {
        check.validate(b.costObject(), b.companyCode());
        Doc d = stores.of("pm").findForUpdate(PmDocTypes.ORDER, b.costObject()).orElseThrow(() -> new PlatformException.Invalid("Maintenance order " + b.costObject() + " does not exist."));
        String cc = Data.str(d.data(), "costCentre");
        if (cc == null) throw new PlatformException.Invalid("Maintenance order " + d.number() + " has no cost centre to book the spare parts on.");
        costing.record(new CostingApi.Actual(cc, b.companyCode(), b.date(), COST_ELEMENT, b.value(), b.currency(), d.number(), "Spares for maintenance order " + d.number() + " (" + b.reference() + ")"), by.username());
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Object> log = new ArrayList<>(m.get("materialsIssues") instanceof List<?> x ? x : List.of());
        log.add(Data.mapOf("reference", b.reference(), "date", b.date().toString(), "value", b.value(), "by", by.username()));
        m.put("materialsIssues", log);
        m.put("partsValue", Data.lng(d.data(), "partsValue") + b.value());
        stores.of("pm").update(d.withData(m));
    }
}
