package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.migration.CrmImporters;
import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.migration.MmA1Importers;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.internal.MaterialChangeImporter;
import com.alphaxine.alphavyne.platform.migration.internal.ImportRunner;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMigrationStore;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.sd.internal.migration.SdA1Importers;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave A1 importers over the real engine: CRM leads, contacts and opportunities, purchasing opening data and material mass change, sales opening data. */
class A1ImportTest {
    private final ErpEnv e = ErpEnv.inMemory();
    private final MigrationService svc;
    private final ImportRunner runner;
    private final Principal user;

    A1ImportTest() {
        var md = e.p.md();
        svc = new MigrationService(new InMemoryMigrationStore(), List.of(new CrmImporters.LeadImporter(e.engine, md), new CrmImporters.ContactImporter(e.engine, md), new CrmImporters.OpportunityImporter(e.engine, md, e.p.records()),
                new MmA1Importers.PriceConditionImporter(e.engine, e.p.org(), md), new MmA1Importers.VendorPurchasingImporter(e.engine, e.p.org(), md), new MmA1Importers.OpenPoImporter(e.engine, e.p.org(), md),
                new MaterialChangeImporter(md), new SdA1Importers.ConditionImporter(e.engine, md, e.p.org()), new SdA1Importers.CreditProfileImporter(e.p.records(), md, e.p.audit(), e.p.clock()), new SdA1Importers.ContractImporter(e.engine, md, e.p.org())), e.p.audit(), e.p.clock());
        runner = new ImportRunner(svc);
        Set<String> perms = new HashSet<>(e.user.permissions());
        perms.addAll(Set.of("migration.import.read", "migration.import.stage", "migration.import.commit", "migration.import.rollback", "masterdata.import.run", "crm.lead.import", "crm.contact.import", "crm.opportunity.import", "mm.pricecond.import", "mm.vendorpurch.import",
                "mm.po.import", "sd.condition.import", "sd.creditprofile.import", "sd.contract.import"));
        user = new Principal("u-mig", "migrator", "Migrator", perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
    }

    private BatchView stage(String importer, String csv) { return svc.stage(new StageRequest(importer, csv, "f.csv", null, null, null), user).batch(); }

    private String commit(String importer, String csv) {
        BatchView b = stage(importer, csv);
        assertEquals(b.total(), b.valid(), svc.rows(b.id(), null, 10, user).toString());
        assertEquals("COMMITTED", runner.commit(b.id(), "ALL", 0, user).status());
        return svc.rows(b.id(), null, 10, user).get(0).ref();
    }

    @Test
    void crmRowsAreCreatedThroughTheEngineAndRepeatedRowsAreSkipped() {
        e.refs.create("crm", CrmDocTypes.PIPELINE_STAGE, new ReferenceService.Change("PROPOSAL", true, Map.of("name", "Proposal (test)", "sequence", 1L, "probabilityBp", 5000L)), e.user);
        String c = e.partner("CUSTOMER");
        String lead = commit("CRM_LEAD", "legacyId,name,source,estimatedValue,owner\nL-1,A. Sharma (demo),WEB,1500.50,rep.one\n");
        Doc d = e.engine.get("crm", CrmDocTypes.LEAD, lead, e.user);
        assertEquals(150_050L, Data.lng(d.data(), "estimatedValue"));
        assertEquals("rep.one", Data.str(d.data(), "owner"));
        assertEquals(1, stage("CRM_LEAD", "legacyId,name,source\nL-1,A. Sharma (demo),WEB\n").duplicate());
        assertEquals(1, stage("CRM_LEAD", "legacyId,name,source\nL-2,,WEB\n").invalid(), "a name is required");
        commit("CRM_CONTACT", "legacyId,name,customer,email\nC-1,R. Das (demo)," + c + ",das@example.test\n");
        assertEquals(1, stage("CRM_CONTACT", "legacyId,name,customer,email\nC-2,X," + c + ",not-an-email\n").invalid());
        String opp = commit("CRM_OPPORTUNITY", "legacyId,name,customer,stage,currency,estimatedValue\nO-1,Renewal (demo)," + c + ",PROPOSAL,INR,100000.00\n");
        assertEquals(10_000_000L, e.engine.get("crm", CrmDocTypes.OPPORTUNITY, opp, e.user).amount());
        assertEquals(1, stage("CRM_OPPORTUNITY", "legacyId,name,stage,currency\nO-2,Bad stage,NOPE,INR\n").invalid());
    }

    @Test
    void purchasingOpeningDataAndMaterialMassChange() {
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
        String v = e.partner("VENDOR"), m = e.material("Steel", "KG");
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), List.of());
        String pc = commit("MM_PRICE_CONDITION", "vendor,material,companyCode,plant,unitPrice,validFrom,validTo\n" + v + "," + m + ",1000,1010,42.50,2026-04-01,2027-03-31\n");
        assertEquals(4_250L, Data.lng(e.engine.get("mm", MmAwardTypes.PRICECOND, pc, e.user).data(), "unitPrice"));
        assertEquals(1, stage("MM_PRICE_CONDITION", "vendor,material,companyCode,plant,unitPrice,validFrom,validTo\n" + v + "," + m + ",1000,1010,42.50,2027-04-01,2026-04-01\n").invalid(), "ends before it starts");
        commit("MM_VENDOR_PURCHASING", "vendor,companyCode,paymentTerms,leadTimeDays\n" + v + ",1000,30 days net,14\n");
        String po = commit("MM_OPEN_PO", "poKey,vendor,companyCode,plant,docDate,material,qty,uom,unitPrice\n4500001," + v + ",1000,1010,2026-10-01," + m + ",10,KG,42.50\n");
        Doc d = e.engine.get("mm", MmDocTypes.PO, po, e.user);
        assertEquals("DRAFT", d.status(), "never released by an import");
        assertEquals(42_500L, d.amount());
        assertEquals(1, stage("MM_OPEN_PO", "poKey,vendor,companyCode,plant,docDate,material,qty,uom,unitPrice\n4500002,,1000,1010,2026-10-01," + m + ",1,KG,1.00\n").invalid(), "the first row needs the vendor");
        commit("MATERIAL_CHANGE", "material,description,active\n" + m + ",Steel plate (renamed),\n");
        assertEquals(1, stage("MATERIAL_CHANGE", "material,description,active\nMAT99999999,x,\n").invalid());
        assertEquals(1, stage("MATERIAL_CHANGE", "material,description,active\n" + m + ",,maybe\n").invalid());
        assertTrue(e.p.md().materialDescription(m).orElse("").contains("renamed"));
    }

    @Test
    void salesOpeningData() {
        String c = e.partner("CUSTOMER"), mat = e.material("Widget", "EA");
        String cond = commit("SD_CONDITION", "conditionType,material,customer,validFrom,value,currency\nPRICE," + mat + ",," + "2026-04-01,100.00,INR\n");
        assertEquals(10_000L, Data.lng(e.engine.get("sd", SdDocTypes.CONDITION, cond, e.user).data(), "value"));
        assertEquals(1, stage("SD_CONDITION", "conditionType,validFrom,value\nPRICE,2026-04-01,100.00\n").invalid(), "a price condition needs a currency");
        commit("SD_CREDIT_PROFILE", "customer,limit,mode\n" + c + ",500000.00,BLOCK\n");
        assertEquals(50_000_000L, Data.lng(e.p.records().of("sd").find("ref.CREDIT_PROFILE", c).orElseThrow().data(), "limit"));
        assertEquals(1, stage("SD_CREDIT_PROFILE", "customer,limit,mode\n" + c + ",1.00,WARN\n").duplicate(), "already imported");
        assertEquals(1, stage("SD_CREDIT_PROFILE", "customer,limit,mode\n" + e.partner("VENDOR") + ",1.00,WARN\n").invalid(), "not a customer");
        String sc = commit("SD_CONTRACT", "legacyId,companyCode,customer,validFrom,validTo,targetValue,material,uom\nSC-1,1000," + c + ",2026-04-01,2027-03-31,1000000.00," + mat + ",EA\n");
        Doc d = e.engine.get("sd", SdExt.CONTRACT, sc, e.user);
        assertEquals("DRAFT", d.status());
        assertEquals(100_000_000L, d.amount());
    }
}
