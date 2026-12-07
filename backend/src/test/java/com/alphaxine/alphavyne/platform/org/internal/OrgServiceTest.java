package com.alphaxine.alphavyne.platform.org.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OrgServiceTest {
    private final TestEnv env = new TestEnv();
    private final OrgService org = env.org;
    private final Principal all = TestEnv.principal("all", Set.of(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));

    private OrgUnit company(String code) { return org.create(new OrgService.UnitRequest("COMPANY_CODE", code, "Company " + code, null, "IN", "INR", null), all); }

    private void structure() {
        company("1000"); company("2000");
        org.create(new OrgService.UnitRequest("PLANT", "1010", "Plant A", "1000", "IN", null, null), all);
        org.create(new OrgService.UnitRequest("PLANT", "1020", "Plant B", "1000", "IN", null, null), all);
        org.create(new OrgService.UnitRequest("PLANT", "2010", "Plant C", "2000", "US", null, null), all);
        org.create(new OrgService.UnitRequest("STORAGE_LOCATION", "0001", "Main store", "1010", null, null, null), all);
        org.create(new OrgService.UnitRequest("COST_CENTRE", "CC100", "Admin", "1000", null, null, null), all);
        org.create(new OrgService.UnitRequest("PROFIT_CENTRE", "PC100", "Services", "2000", null, null, null), all);
    }

    @Test void buildsTheWholeHierarchyAndExposesItThroughTheApi() {
        structure();
        assertTrue(org.companyCodeExists("1000"));
        assertEquals("INR", org.companyCurrency("1000").orElseThrow());
        assertTrue(org.plantExists("1010"));
        assertFalse(org.plantExists("9999"));
        assertEquals("1010:0001", org.list(OrgUnitType.STORAGE_LOCATION, all).get(0).key());
        assertEquals("1000", org.list(OrgUnitType.STORAGE_LOCATION, all).get(0).companyCode());   // derived from the plant
        assertEquals(1, env.audit.events.stream().filter(e -> e.action().equals("UNIT_CREATED") && e.objectId().equals("1010:0001")).count());
    }

    @Test void validationReportsEveryProblem() {
        PlatformException e = assertThrows(PlatformException.Invalid.class, () -> org.create(
                new OrgService.UnitRequest("COMPANY_CODE", "a", "", null, "india", "XXX", null), all));
        assertTrue(e.errors().size() >= 2, e.errors().toString());
        assertThrows(PlatformException.Invalid.class, () -> org.create(new OrgService.UnitRequest("WAREHOUSE", "1", "x", null, null, null, null), all));
        company("1000");
        assertThrows(PlatformException.Conflict.class, () -> company("1000"));
        assertThrows(PlatformException.Invalid.class, () -> org.create(new OrgService.UnitRequest("PLANT", "1010", "P", "7777", "IN", null, null), all));
        assertThrows(PlatformException.Invalid.class, () -> org.create(new OrgService.UnitRequest("STORAGE_LOCATION", "0001", "S", "1010", null, null, null), all));
    }

    @Test void currencyMustExistInMasterData() {
        assertThrows(PlatformException.Invalid.class, () -> org.create(new OrgService.UnitRequest("COMPANY_CODE", "1000", "x", null, "IN", "ZZZ", null), all));
    }

    @Test void usersSeeOnlyUnitsInsideTheirScopes() {
        structure();
        Principal c1000 = TestEnv.principal("c", Set.of(), Map.of("COMPANY_CODE", Set.of("1000"), "PLANT", Set.of("1010")));
        assertEquals(List.of("1000"), org.list(OrgUnitType.COMPANY_CODE, c1000).stream().map(OrgUnit::key).toList());
        assertEquals(List.of("1010"), org.list(OrgUnitType.PLANT, c1000).stream().map(OrgUnit::key).toList());   // 1020 hidden by plant scope
        assertEquals(List.of("CC100"), org.list(OrgUnitType.COST_CENTRE, c1000).stream().map(OrgUnit::key).toList());
        assertTrue(org.list(OrgUnitType.PROFIT_CENTRE, c1000).isEmpty());
        Principal none = TestEnv.principal("n", Set.of(), Map.of());
        assertTrue(org.list(OrgUnitType.COMPANY_CODE, none).isEmpty());
    }

    @Test void writesOutsideTheScopeAreForbidden() {
        structure();
        Principal c1000 = TestEnv.principal("c", Set.of(), Map.of("COMPANY_CODE", Set.of("1000"), "PLANT", Set.of("1010")));
        assertThrows(PlatformException.Forbidden.class, () -> org.create(new OrgService.UnitRequest("COST_CENTRE", "CC200", "x", "2000", null, null, null), c1000));
        assertThrows(PlatformException.Forbidden.class, () -> org.update(OrgUnitType.PLANT, "2010", new OrgService.UnitUpdate("Renamed", null, null), c1000));
        assertThrows(PlatformException.Forbidden.class, () -> org.update(OrgUnitType.PLANT, "1020", new OrgService.UnitUpdate("Renamed", null, null), c1000));
        org.update(OrgUnitType.PLANT, "1010", new OrgService.UnitUpdate("Renamed", null, null), c1000);
        assertEquals("Renamed", org.list(OrgUnitType.PLANT, all).get(0).name());
        org.create(new OrgService.UnitRequest("COST_CENTRE", "CC101", "ok", "1000", null, null, null), c1000);
    }

    @Test void creatingACompanyCodeNeedsAccessToAllCompanyCodes() {
        Principal restricted = TestEnv.principal("r", Set.of(), Map.of("COMPANY_CODE", Set.of("1000")));
        assertThrows(PlatformException.Forbidden.class, () -> org.create(new OrgService.UnitRequest("COMPANY_CODE", "3000", "x", null, "IN", "INR", null), restricted));
    }

    @Test void cannotDeactivateAUnitWithActiveChildren() {
        structure();
        assertThrows(PlatformException.Invalid.class, () -> org.update(OrgUnitType.COMPANY_CODE, "1000", new OrgService.UnitUpdate(null, null, false), all));
        assertThrows(PlatformException.Invalid.class, () -> org.update(OrgUnitType.PLANT, "1010", new OrgService.UnitUpdate(null, null, false), all));
        org.update(OrgUnitType.STORAGE_LOCATION, "1010:0001", new OrgService.UnitUpdate(null, null, false), all);
        org.update(OrgUnitType.PLANT, "1010", new OrgService.UnitUpdate(null, null, false), all);
        assertFalse(org.plantExists("1010"));                      // inactive units are invisible to other modules
        assertEquals(2, env.audit.events.stream().filter(e -> e.action().equals("UNIT_UPDATED")).count());
    }
}
