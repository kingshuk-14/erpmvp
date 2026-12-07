package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.mm.api.CostObjectBooking;
import com.alphaxine.alphavyne.platform.security.Principal;
import org.springframework.stereotype.Component;

/** Material issued to a cost centre becomes an actual of that cost centre in Controlling (MM-014, CO-007). */
@Component
public class CostCentreBooking implements CostObjectBooking {
    public static final String COST_ELEMENT = "MATERIAL_CONSUMPTION";
    private final CostingApi costing;

    public CostCentreBooking(CostingApi costing) { this.costing = costing; }

    @Override public String type() { return "COST_CENTER"; }

    @Override
    public void book(Booking b, Principal by) {
        costing.record(new CostingApi.Actual(b.costObject(), b.companyCode(), b.date(), COST_ELEMENT, b.value(), b.currency(), b.reference(), b.text()), by.username());
    }
}
