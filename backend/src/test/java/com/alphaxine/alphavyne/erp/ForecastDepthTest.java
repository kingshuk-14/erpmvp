package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.service.CrmFlows;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CRM-001 / CRM-005 depth: forecast categories, quota attainment per owner and month, campaign return on spend (in-memory real services). */
class ForecastDepthTest {
    private static Doc opp(O2cScenarioTest.Fixture f, String stage, String close, long value, Object... more) {
        Map<String, Object> h = ErpEnv.m("name", "Deal " + value, "customer", f.customer, "stage", stage, "currency", "INR", "expectedClose", close, "estimatedValue", value);
        for (int i = 0; i < more.length; i += 2) h.put((String) more[i], more[i + 1]);
        return f.e.create("crm", CrmDocTypes.OPPORTUNITY, h, null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void categoriesFollowTheStageProbabilityUnlessSetByHandAndAttainmentComparesWithTheQuota() {
        O2cScenarioTest.Fixture f = CrmScenarioTest.fixture();
        ErpEnv e = f.e;
        e.p.config().values.put("crm.forecast.commit_from_bp", 7500L);
        e.p.config().values.put("crm.forecast.best_case_from_bp", 5000L);
        assertEquals("BEST_CASE", e.crmForecast.category(opp(f, "PROPOSAL", "2026-12-15", 100_000L)));
        assertEquals("COMMIT", e.crmForecast.category(opp(f, "NEGOTIATION", "2026-12-20", 60_000L)));
        assertEquals("PIPELINE", e.crmForecast.category(opp(f, "PROSPECTING", "2026-12-28", 40_000L)));
        assertEquals("OMITTED", e.crmForecast.category(opp(f, "NEGOTIATION", "2026-12-21", 25_000L, "forecastCategory", "OMITTED")));
        Doc won = opp(f, "NEGOTIATION", "2026-11-25", 30_000L);
        e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, won.number(), "win", Map.of(), e.user);
        e.refs.create("crm", CrmDocTypes.QUOTA, new ReferenceService.Change("SALES-2026-11", true, Map.of("owner", "sales.user", "period", "2026-11", "currency", "INR", "amount", 100_000L)), e.user);
        e.refs.create("crm", CrmDocTypes.QUOTA, new ReferenceService.Change("SALES-2026-12", true, Map.of("owner", "sales.user", "period", "2026-12", "currency", "INR", "amount", 200_000L)), e.user);

        Map<String, Object> r = e.crmForecast.attainment("2026-11", "2026-12", e.user);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(2, rows.size());
        Map<String, Object> nov = rows.get(0), dec = rows.get(1);
        assertEquals("2026-11", nov.get("month"));
        assertEquals(100_000L, Data.lng(nov, "quota"));
        assertEquals(30_000L, Data.lng(nov, "won"));
        assertEquals(3_000L, Data.lng(nov, "attainmentBp"));
        assertEquals(70_000L, Data.lng(nov, "gapToQuota"));
        assertEquals(200_000L, Data.lng(dec, "quota"));
        assertEquals(60_000L, Data.lng(dec, "commit"));
        assertEquals(100_000L, Data.lng(dec, "bestCase"));
        assertEquals(40_000L, Data.lng(dec, "pipeline"));
        assertEquals(25_000L, Data.lng(dec, "omitted"));
        assertEquals(3_000L, Data.lng(dec, "projectedBp"), "won + commit against the quota");
        assertEquals(0L, Data.lng(dec, "won"));
        // a narrower range leaves out the other month; an inactive quota and another currency are not added
        assertEquals(1, ((List<?>) e.crmForecast.attainment("2026-12", "2026-12", e.user).get("rows")).size());
        e.refs.update("crm", CrmDocTypes.QUOTA, "SALES-2026-12", new ReferenceService.Change("SALES-2026-12", false, Map.of("owner", "sales.user", "period", "2026-12", "currency", "INR", "amount", 200_000L)), e.user);
        assertEquals(0L, Data.lng(((List<Map<String, Object>>) e.crmForecast.attainment("2026-12", "2026-12", e.user).get("rows")).get(0), "quota"));
        assertThrows(PlatformException.Invalid.class, () -> e.crmForecast.attainment("2026-12", "2026-11", e.user));
        assertThrows(PlatformException.Invalid.class, () -> e.crmForecast.attainment("Dec", "2026-12", e.user));
    }

    @Test
    void campaignResponseShowsConversionCostPerWinAndReturn() {
        O2cScenarioTest.Fixture f = CrmScenarioTest.fixture();
        ErpEnv e = f.e;
        Doc c = e.create("crm", CrmDocTypes.CAMPAIGN, ErpEnv.m("name", "Trade fair (demo)", "channel", "EVENT", "startDate", "2026-11-01", "endDate", "2026-11-30", "budget", 90_000L), null);
        Doc a = CrmScenarioTest.lead(e, "Lead A", "CAMPAIGN", "campaign", c.number(), "estimatedValue", 200_000L);
        CrmScenarioTest.lead(e, "Lead B", "CAMPAIGN", "campaign", c.number());
        Map<String, Object> conv = e.crm.convertLead(new CrmFlows.ConvertRequest(a.number(), f.customer, null, "PROSPECTING", "INR", null), e.user);
        e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, (String) conv.get("opportunity"), "win", Map.of(), e.user);
        Map<String, Object> r = e.crm.campaignResponse(c.number(), e.user);
        assertEquals(200_000L, Data.lng(r, "wonValue"));
        assertEquals(5_000L, Data.lng(r, "conversionBp"), "one of two leads became an opportunity");
        assertEquals(90_000L, Data.lng(r, "costPerWin"));
        assertEquals(12_222L, Data.lng(r, "roiBp"), "(200,000 - 90,000) / 90,000");
        assertTrue(String.valueOf(r.get("attribution")).contains("First touch"));
    }
}
