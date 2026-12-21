package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.app.CommercialFileStores;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.internal.DmsService;
import com.alphaxine.alphavyne.platform.documents.internal.ObjectBlobStore;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.storage.internal.LocalDiskObjectStore;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW2;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Integration of wave 2: CRM and Sourcing files (CrmFiles, SrcFiles) are kept by the platform document store through the attachment API, behind the module switch AND documents.dms.enabled; the guard of the reference type checks permission and existence. */
class IntegrationFilesW2Test {
    static final class Fix {
        final CommercialW2Env e = CommercialW2Env.inMemory();
        final Principal clerk = TestEnv.principal("clerk", Set.of(CrmW2.P_FILES, CrmW2.P_FILES_READ, SrcW2.P_FILES, SrcW2.P_FILES_READ), Map.of());
        final Principal reader = TestEnv.principal("reader", Set.of(), Map.of());
        final DmsService dms;
        final CommercialFileStores.DmsCrmFiles crmFiles;
        final CommercialFileStores.DmsSrcFiles srcFiles;

        Fix() throws Exception {
            var blobs = new ObjectBlobStore(new LocalDiskObjectStore(Files.createTempDirectory("w2files")), 100000);
            dms = new DmsService(e.p.records(), blobs, e.p.config(), e.p.audit(), new TestEnv.MutableClock(Instant.parse("2026-12-01T10:00:00Z")),
                    List.of(new CommercialFileStores.CrmFileGuard(e.p.records(), e.p.config()), new CommercialFileStores.SrcFileGuard(e.p.records(), e.p.config())), List.of());
            crmFiles = new CommercialFileStores.DmsCrmFiles(dms, e.p.config());
            srcFiles = new CommercialFileStores.DmsSrcFiles(dms, e.p.config());
            e.crmW2.setFiles(List.of(new com.alphaxine.alphavyne.crm.internal.service.UnavailableCrmFiles(), crmFiles));
            e.srcW2.setFiles(List.of(new com.alphaxine.alphavyne.src.internal.service.UnavailableSrcFiles(), srcFiles));
            e.p.config().values.put("documents.upload.scan_required", false);
        }

        void on() {
            e.p.config().values.put("documents.dms.enabled", true);
            e.p.config().values.put(CrmW2.CFG_FILES, true); e.p.config().values.put(CrmW2.CFG_FILES_MAX, 1000L); e.p.config().values.put(CrmW2.CFG_FILES_TYPES, "application/pdf");
            e.p.config().values.put(SrcW2.CFG_FILES, true); e.p.config().values.put(SrcW2.CFG_FILES_MAX, 1000L); e.p.config().values.put(SrcW2.CFG_FILES_TYPES, "application/pdf");
        }
    }

    static final byte[] PDF = "%PDF-1.4 x".getBytes();

    @Test void crmFilesAreKeptByTheDocumentStoreOnlyWhileBothSwitchesAreOnAndTheGuardAgrees() throws Exception {
        Fix f = new Fix();
        Doc lead = f.e.create("crm", CrmDocTypes.LEAD, m("name", "A. Sharma", "organisation", "Acme", "source", "WEB", "email", "a@acme.example"), null);
        CurrentUser.set(f.clerk);
        try {
            assertFalse(f.crmFiles.available(), "document store off");
            assertThrows(PlatformException.Conflict.class, () -> f.e.crmW2.attach("LEAD", lead.number(), "a.pdf", "application/pdf", PDF, "clerk"));
            f.on();
            assertTrue(f.crmFiles.available());
            var ref = f.e.crmW2.attach("LEAD", lead.number(), "..\\x\\offer.pdf", "application/pdf", PDF, "clerk");
            assertEquals("offer.pdf", ref.name());
            assertEquals(PDF.length, ref.size());
            assertEquals(1, f.e.crmW2.filesOf("LEAD", lead.number()).size());
            assertThrows(PlatformException.Forbidden.class, () -> f.e.crmW2.filesOf("LEAD", "L-NONE"), "a document that does not exist: the guard refuses");
            assertThrows(PlatformException.NotFound.class, () -> f.e.crmW2.attach("LEAD", "L-NONE", "a.pdf", "application/pdf", PDF, "clerk"));
            assertThrows(PlatformException.Forbidden.class, () -> f.crmFiles.put("LEAD", lead.number(), "a.pdf", "application/pdf", PDF, "somebody-else"), "only in the name of the signed-in user");
            // the attachment endpoints of the documents module cannot get around the module permission
            assertThrows(PlatformException.Forbidden.class, () -> f.dms.list(CommercialFileStores.CRM_REF, "LEAD:" + lead.number(), f.reader));
            assertThrows(PlatformException.Forbidden.class, () -> f.dms.attach(CommercialFileStores.CRM_REF, "LEAD:" + lead.number(), "b.pdf", "application/pdf", PDF, null, f.reader));
            f.e.p.config().values.put(CrmW2.CFG_FILES, false);
            assertThrows(PlatformException.Forbidden.class, () -> f.dms.list(CommercialFileStores.CRM_REF, "LEAD:" + lead.number(), f.clerk), "the module switch applies to the guard too");
        } finally { CurrentUser.clear(); }
    }

    @Test void sourcingFilesAreKeptByTheDocumentStoreAndRefuseWithoutSignInOrWithTheStoreOff() throws Exception {
        Fix f = new Fix();
        String mat = f.e.material("Consulting day", "EA");
        Doc rfq = f.e.engine.create("src", SrcDocTypes.RFQ, m("companyCode", "1000", "plant", "1010", "title", "Files", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(m("material", mat, "qty", 1, "uom", "EA")), f.e.user);
        f.on();
        assertThrows(PlatformException.Unauthorized.class, () -> f.srcFiles.put("RFQ", rfq.number(), "a.pdf", "application/pdf", PDF, "clerk"), "nobody signed in");
        CurrentUser.set(f.clerk);
        try {
            var ref = f.e.srcW2.attach("RFQ", rfq.number(), "spec.pdf", "application/pdf", PDF, f.clerk);
            assertEquals("spec.pdf", ref.name());
            assertEquals(1, f.e.srcW2.filesOf("RFQ", rfq.number()).size());
            assertThrows(PlatformException.Invalid.class, () -> f.srcFiles.put("RFQ", "x|y", "a.pdf", "application/pdf", PDF, "clerk"), "bad reference");
            f.e.p.config().values.put("documents.dms.enabled", false);
            assertFalse(f.srcFiles.available());
            assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.attach("RFQ", rfq.number(), "b.pdf", "application/pdf", PDF, f.clerk));
        } finally { CurrentUser.clear(); }
    }
}
