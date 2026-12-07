package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MM-014 / CO-007: a goods issue to a cost centre also becomes an actual cost of that cost centre in Controlling, in the same transaction as the accounting posting. */
class MmCostBookingTest {
    @Test
    void anIssueToACostCentreBooksItsValueAsAnActualInControlling() {
        SalesExtFixture f = new SalesExtFixture();
        f.e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("CC-PROD", true, Map.of("name", "Production", "activityRatePerHour", 0L, "profitCentre", "PC-1")), f.e.user);
        Doc mv = f.e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR",
                "costObject", "CC-PROD", "costObjectType", "COST_CENTER"), List.of(ErpEnv.m("material", f.goods, "qty", 5L)));
        mv = f.e.act("mm", MmDocTypes.MOVE, mv.number(), "post", f.e.user);
        assertEquals(20_000L, Data.lng(mv.data(), "costBooked"), "5 pieces at the moving-average cost 40.00");
        List<Doc> actuals = f.e.p.records().of("co").list(RecordStore.Query.of(CoDocTypes.ACTUAL).data("costCentre", "CC-PROD"));
        assertEquals(1, actuals.size());
        assertEquals(20_000L, actuals.get(0).amount());
        assertEquals("MATERIAL_CONSUMPTION", Data.str(actuals.get(0).data(), "costElement"));
        assertTrue(Data.str(actuals.get(0).data(), "description").contains(mv.number()));
        // an issue to a type nobody books (no type given) stays an accounting posting
        Doc plain = f.e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "costObject", "WHATEVER"), List.of(ErpEnv.m("material", f.goods, "qty", 1L)));
        plain = f.e.act("mm", MmDocTypes.MOVE, plain.number(), "post", f.e.user);
        assertEquals(null, plain.data().get("costBooked"));
    }
}
