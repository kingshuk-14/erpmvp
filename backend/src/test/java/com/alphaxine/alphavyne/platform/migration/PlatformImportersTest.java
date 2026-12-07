package com.alphaxine.alphavyne.platform.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.masterdata.internal.BusinessPartnerImporter;
import com.alphaxine.alphavyne.platform.masterdata.internal.MaterialImporter;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.org.internal.CostCentreImporter;
import com.alphaxine.alphavyne.platform.org.internal.OrgUnitImporter;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Org structure, cost centres, business partners and materials through the real services. */
class PlatformImportersTest {
    private final TestEnv env = new TestEnv();
    private final MigrationService svc = new MigrationService(new InMemoryMigrationStore(), List.of(new OrgUnitImporter(env.org), new CostCentreImporter(env.org),
            new BusinessPartnerImporter(env.masterData), new MaterialImporter(env.masterData)), env.audit, env.clock);
    private final ImportRunner runner = new ImportRunner(svc);
    private final Principal user = TestEnv.principal("mig", Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback",
            "org.unit.import", "masterdata.import.run", "org.unit.write", "org.unit.read"), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));

    private BatchView stage(String importer, String csv) { return svc.stage(new StageRequest(importer, csv, "f.csv", null, null, null), user).batch(); }

    @Test void orgUnitsLoadParentsFirstAndCostCentresReferenceTheCompany() {
        BatchView units = stage("ORG_UNIT", "type,code,name,parent,country,currency\nCOMPANY_CODE,D100,Demo Works Ltd,,IN,INR\nPLANT,D110,Demo Plant,D100,IN,\n");
        assertEquals(2, units.valid(), svc.rows(units.id(), null, 10, user).toString());
        runner.commit(units.id(), "ALL", 0, user);
        assertTrue(env.org.companyCodeExists("D100"));
        assertTrue(env.org.plantExists("D110"));
        BatchView cc = stage("COST_CENTRE", "companyCode,code,name\nD100,CCD1,Machining\nZZZ,CCD2,Orphan\n");
        assertEquals(1, cc.valid(), svc.rows(cc.id(), null, 10, user).toString());
        assertEquals(1, cc.invalid());
    }

    @Test void businessPartnersAndMaterialsAreCreatedOnceAndCanBeRolledBack() {
        BatchView bp = stage("BUSINESS_PARTNER", "legacyId,kind,name,roles,country\nC-1,ORGANISATION,Fictional Buyer Ltd,CUSTOMER,IN\nV-1,ORGANISATION,Fictional Steel Ltd,VENDOR|CUSTOMER,IN\nBAD,ORGANISATION,Nobody,WIZARD,IN\n");
        assertEquals(2, bp.valid());
        assertEquals(1, bp.invalid());
        BatchView ok = stage("BUSINESS_PARTNER", "legacyId,kind,name,roles,country\nC-1,ORGANISATION,Fictional Buyer Ltd,CUSTOMER,IN\nV-1,ORGANISATION,Fictional Steel Ltd,VENDOR|CUSTOMER,IN\n");
        runner.commit(ok.id(), "ALL", 0, user);
        String number = svc.rows(ok.id(), null, 5, user).get(0).ref();
        assertTrue(env.masterData.businessPartnerHasRole(number, "CUSTOMER"));
        BatchView rerun = stage("BUSINESS_PARTNER", "legacyId,kind,name,roles,country\nC-1,ORGANISATION,Fictional Buyer Ltd,CUSTOMER,IN\n");
        assertEquals(1, rerun.duplicate());
        BatchView mat = stage("MATERIAL", "legacyId,description,materialType,baseUom\nM-1,Steel plate (demo),RAW,KG\nM-2,Bad unit,RAW,ZZZZ\n");
        assertEquals(1, mat.valid());
        assertEquals(1, mat.invalid());
        assertEquals("ROLLED_BACK", svc.rollback(ok.id(), user).status());
        assertTrue(!env.masterData.businessPartnerHasRole(number, "CUSTOMER"));   // switched off
    }
}
