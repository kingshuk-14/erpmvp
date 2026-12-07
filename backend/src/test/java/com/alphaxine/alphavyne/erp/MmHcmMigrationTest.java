package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.migration.EmployeeImporter;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.migration.MaterialPlantImporter;
import com.alphaxine.alphavyne.mm.internal.migration.StockOpeningImporter;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Material valuation setup, opening stock and employee importers over the real document engine, stock and posting services. */
class MmHcmMigrationTest {
    private final ErpEnv e = ErpEnv.inMemory();
    private final MigrationService svc;
    private final ImportRunner runner;
    private final Principal user;

    MmHcmMigrationTest() {
        svc = new MigrationService(new InMemoryMigrationStore(), List.of(new MaterialPlantImporter(e.engine, e.stock, e.p.org(), e.p.md()),
                new StockOpeningImporter(e.engine, e.stock, e.p.org(), e.p.md()), new EmployeeImporter(e.engine, e.p.org())), e.p.audit(), e.p.clock());
        runner = new ImportRunner(svc);
        Set<String> perms = new HashSet<>(e.user.permissions());
        perms.addAll(Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", "mm.material_plant.import", "mm.stock_opening.import", "hcm.employee.import"));
        user = new Principal("u-mig", "migrator", "Migrator", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw material")), e.user);
    }

    private BatchView stage(String importer, String csv) { return svc.stage(new StageRequest(importer, csv, "f.csv", null, null, null), user).batch(); }

    @Test void valuationSetupThenOpeningStockPostsThroughTheMovementProcess() {
        String m = e.material("Steel plate", "KG");
        BatchView noSetup = stage("STOCK_OPENING", "material,companyCode,plant,storageLocation,quantity,unitValue,postingDate\n" + m + ",1000,1010,0001,100,42.50,2026-11-20\n");
        assertEquals(1, noSetup.invalid(), "no valuation setup yet");
        assertTrue(svc.rows(noSetup.id(), "INVALID", 5, user).get(0).errors().get(0).contains("MATERIAL_PLANT"));

        BatchView setup = stage("MATERIAL_PLANT", "material,companyCode,plant,valuationClass\n" + m + ",1000,1010,RM\n" + m + ",1000,1010,RM\n");
        assertEquals(1, setup.duplicate() + setup.invalid() - 0, "the same material and plant twice in one file is flagged");
        BatchView setupOk = stage("MATERIAL_PLANT", "material,companyCode,plant,valuationClass\n" + m + ",1000,1010,RM\n");
        assertEquals("COMMITTED", runner.commit(setupOk.id(), "ALL", 0, user).status());
        BatchView again = stage("MATERIAL_PLANT", "material,companyCode,plant,valuationClass\n" + m + ",1000,1010,RM\n");
        assertEquals(1, again.duplicate());

        BatchView stock = stage("STOCK_OPENING", "material,companyCode,plant,storageLocation,quantity,unitValue,postingDate\n" + m + ",1000,1010,0001,100,42.50,2026-11-20\n");
        assertEquals(1, stock.valid(), svc.rows(stock.id(), null, 5, user).toString());
        assertEquals("COMMITTED", runner.commit(stock.id(), "ALL", 0, user).status());
        var v = e.stock.valuations(m, "1010").get(0);
        assertEquals(100_000, v.qtyMilli());
        assertEquals(4_250L * 100, v.value());
        String mm = svc.rows(stock.id(), null, 5, user).get(0).ref();
        Doc move = e.engine.get("mm", MmDocTypes.MOVE, mm, e.user);
        assertEquals("POSTED", move.status());
        assertTrue(Data.str(move.data(), "fiNumber") != null, "the movement posted its inventory-adjustment document");
        assertThrows(PlatformException.Conflict.class, () -> svc.rollback(stock.id(), user));
    }

    @Test void stockOpeningRejectsBadAmountsAndDuplicateLines() {
        String m = e.material("Bolt", "EA");
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), List.of());
        BatchView b = stage("STOCK_OPENING", "material,companyCode,plant,storageLocation,quantity,unitValue,postingDate\n"
                + m + ",1000,1010,0001,-1,5.00,2026-11-20\n" + m + ",1000,1010,0001,1,0,2026-11-20\n" + m + ",1000,1010,0001,1,1.234,2026-11-20\n");
        assertEquals(3, b.invalid());
    }

    @Test void employeesLoadManagersFirstAndResolveLegacyIds() {
        String csv = "legacyId,name,companyCode,costCentre,position,employmentType,joiningDate,manager\n"
                + "E-1,Dev Boss (demo),1000,CC1,Plant head,PERMANENT,2020-04-01,\n"
                + "E-2,Anna (demo),1000,CC1,Operator,PERMANENT,2024-06-03,E-1\n";
        BatchView b = stage("EMPLOYEE", csv);
        assertEquals(2, b.valid(), svc.rows(b.id(), null, 5, user).toString());
        assertEquals("COMMITTED", runner.commit(b.id(), "ALL", 0, user).status());
        var rows = svc.rows(b.id(), null, 5, user);
        Doc anna = e.engine.get("hcm", HcmDocTypes.EMPLOYEE, rows.get(1).ref(), e.user);
        assertEquals(rows.get(0).ref(), Data.str(anna.data(), "manager"));
        BatchView late = stage("EMPLOYEE", "legacyId,name,companyCode,costCentre,position,employmentType,joiningDate,manager\nE-3,Ben (demo),1000,CC1,Operator,PERMANENT,2024-06-03,E-2\nE-4,Bad (demo),1000,CC1,Operator,SOMETHING,2024-06-03,\n");
        assertEquals(1, late.valid());
        assertEquals(1, late.invalid());
        assertThrows(PlatformException.Conflict.class, () -> svc.rollback(b.id(), user));
    }
}
