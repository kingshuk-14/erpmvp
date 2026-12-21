package com.alphaxine.alphavyne.gapw2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentGuard;
import com.alphaxine.alphavyne.platform.documents.api.DocumentPermissions;
import com.alphaxine.alphavyne.platform.documents.api.UploadScanner;
import com.alphaxine.alphavyne.platform.documents.internal.DmsService;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentsConfigKeys;
import com.alphaxine.alphavyne.platform.documents.internal.ObjectBlobStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.storage.internal.LocalDiskObjectStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.MapConfig;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** PLATFORM-096: document store with folders, versions, check-out; file attachments guarded by the owner module. */
class W2DmsTest {
    final MapConfig cfg = new MapConfig();
    final RecordingAudit audit = new RecordingAudit();
    final List<AttachmentGuard> guards = new ArrayList<>();
    final List<UploadScanner> scanners = new ArrayList<>();
    final DmsService dms;
    final Principal writer = TestEnv.principal("ann", Set.of(DocumentPermissions.DMS_READ, DocumentPermissions.DMS_WRITE), Map.of());
    final Principal other = TestEnv.principal("bob", Set.of(DocumentPermissions.DMS_READ, DocumentPermissions.DMS_WRITE), Map.of());
    final Principal manager = TestEnv.principal("mgr", Set.of(DocumentPermissions.DMS_READ, DocumentPermissions.DMS_WRITE, DocumentPermissions.DMS_MANAGE), Map.of());

    W2DmsTest() throws Exception {
        var blobs = new ObjectBlobStore(new LocalDiskObjectStore(Files.createTempDirectory("w2dms")), 100000);
        dms = new DmsService(new InMemoryRecordStores(), blobs, cfg, audit, new TestEnv.MutableClock(Instant.parse("2026-12-01T10:00:00Z")), guards, scanners);
        cfg.put(DocumentsConfigKeys.BLOCKED, List.of("exe"));
    }

    static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    @Test void offByDefault() {
        assertThrows(PlatformException.Conflict.class, () -> dms.folders(writer));
        assertThrows(PlatformException.Conflict.class, () -> dms.upload("x", "n", "a.txt", "text/plain", b("x"), null, writer));
    }

    @Test void foldersVersionsAndDownload() {
        cfg.put(DocumentsConfigKeys.DMS_ENABLED, true);
        dms.createFolder("", "Contracts", null, null, manager);
        dms.createFolder("Contracts", "2026", null, null, manager);
        assertThrows(PlatformException.Invalid.class, () -> dms.createFolder("", "../x", null, null, manager));
        Map<String, Object> up = dms.upload("Contracts/2026", "MSA", "msa.txt", "text/plain", b("v1"), "first", writer);
        String n = (String) up.get("number");
        dms.newVersion(n, "msa.txt", "text/plain", b("version two"), "edit", writer);
        assertEquals(2, dms.versions(n, other).size());
        assertEquals("version two", new String(Base64.getDecoder().decode((String) dms.download(n, null, other).get("base64")), StandardCharsets.UTF_8));
        assertEquals("v1", new String(Base64.getDecoder().decode((String) dms.download(n, 1, other).get("base64")), StandardCharsets.UTF_8));
        assertEquals(1, dms.documents("Contracts/2026", null, other).size());
        assertEquals(0, dms.documents("Contracts/2026", "zzz", other).size());
        assertThrows(PlatformException.Conflict.class, () -> dms.removeFolder("Contracts/2026", manager), "not empty");
        assertTrue(audit.count("DMS_VERSION_ADDED") == 1 && audit.count("DMS_DOCUMENT_ADDED") == 1);
    }

    @Test void checkOutBlocksOthersUntilCheckInOrForce() {
        cfg.put(DocumentsConfigKeys.DMS_ENABLED, true);
        dms.createFolder("", "Docs", null, null, manager);
        String n = (String) dms.upload("Docs", null, "a.txt", "text/plain", b("1"), null, writer).get("number");
        dms.checkOut(n, writer);
        assertThrows(PlatformException.Conflict.class, () -> dms.newVersion(n, "a.txt", "text/plain", b("2"), null, other));
        assertThrows(PlatformException.Conflict.class, () -> dms.checkOut(n, other));
        assertThrows(PlatformException.Forbidden.class, () -> dms.cancelCheckOut(n, other));
        dms.checkInWithVersion(n, "a.txt", "text/plain", b("3"), "done", writer);
        assertEquals(2, dms.versions(n, writer).size());
        dms.newVersion(n, "a.txt", "text/plain", b("4"), null, other);       // free again
        dms.checkOut(n, writer);
        dms.cancelCheckOut(n, manager);                                       // forced
        assertEquals(3, dms.versions(n, writer).size());
    }

    @Test void folderAccessPermissionIsInheritedAndHidesTheFolder() {
        cfg.put(DocumentsConfigKeys.DMS_ENABLED, true);
        dms.createFolder("", "HR", "hcm.employee.read", null, manager);
        dms.createFolder("HR", "Offers", null, null, manager);
        assertEquals(0, dms.folders(writer).size());
        assertEquals(2, dms.folders(manager).size());
        assertThrows(PlatformException.Forbidden.class, () -> dms.upload("HR/Offers", null, "o.txt", "text/plain", b("x"), null, writer));
        Principal hr = TestEnv.principal("hr", Set.of(DocumentPermissions.DMS_READ, DocumentPermissions.DMS_WRITE, "hcm.employee.read"), Map.of());
        String n = (String) dms.upload("HR/Offers", null, "o.txt", "text/plain", b("x"), null, hr).get("number");
        assertThrows(PlatformException.Forbidden.class, () -> dms.download(n, null, writer));
    }

    @Test void contentRulesAndScanner() {
        cfg.put(DocumentsConfigKeys.DMS_ENABLED, true);
        dms.createFolder("", "F", null, null, manager);
        assertThrows(PlatformException.Invalid.class, () -> dms.upload("F", null, "run.exe", "application/octet-stream", b("MZ"), null, writer));
        assertThrows(PlatformException.Invalid.class, () -> dms.upload("F", null, "e.txt", "text/plain", new byte[0], null, writer));
        cfg.put(DocumentsConfigKeys.MAX_BYTES, 5L);
        assertThrows(PlatformException.Invalid.class, () -> dms.upload("F", null, "big.txt", "text/plain", b("123456"), null, writer));
        cfg.put(DocumentsConfigKeys.MAX_BYTES, 0L);
        cfg.put(DocumentsConfigKeys.SCAN_REQUIRED, true);
        assertThrows(PlatformException.Conflict.class, () -> dms.upload("F", null, "a.txt", "text/plain", b("x"), null, writer), "no scanner: fail closed");
        scanners.add((f, c, d) -> new String(d, StandardCharsets.UTF_8).contains("EICAR") ? "test signature" : null);
        assertThrows(PlatformException.Invalid.class, () -> dms.upload("F", null, "a.txt", "text/plain", b("EICAR"), null, writer));
        dms.upload("F", null, "a.txt", "text/plain", b("clean"), null, writer);
        cfg.put(DocumentsConfigKeys.MAX_VERSIONS, 1L);
        String n = (String) dms.documents("F", null, writer).get(0).get("number");
        assertThrows(PlatformException.Conflict.class, () -> dms.newVersion(n, "a.txt", "text/plain", b("y"), null, writer));
    }

    @Test void removalKeepsVersionsAndOnlyOwnerOrManagerMayRemove() {
        cfg.put(DocumentsConfigKeys.DMS_ENABLED, true);
        dms.createFolder("", "F", null, null, manager);
        String n = (String) dms.upload("F", null, "a.txt", "text/plain", b("x"), null, writer).get("number");
        assertThrows(PlatformException.Forbidden.class, () -> dms.removeDocument(n, other));
        dms.removeDocument(n, writer);
        assertEquals(0, dms.documents("F", null, writer).size());
        assertThrows(PlatformException.NotFound.class, () -> dms.download(n, null, writer));
        dms.restoreDocument(n, manager);
        assertEquals(1, dms.documents("F", null, writer).size());
        assertEquals(1, dms.versions(n, writer).size());
    }

    @Test void attachmentsFollowTheOwnersGuardAndFailClosedWithoutOne() {
        cfg.put(DocumentsConfigKeys.DMS_ENABLED, true);
        assertThrows(PlatformException.Conflict.class, () -> dms.attach("demo.thing", "1", "a.txt", "text/plain", b("x"), null, writer));
        guards.add(new AttachmentGuard() {
            @Override public String refType() { return "demo.thing"; }
            @Override public boolean canRead(String id, Principal p) { return !p.username().equals("bob"); }
            @Override public boolean canWrite(String id, Principal p) { return p.username().equals("ann"); }
        });
        dms.attach("demo.thing", "1", "cv.txt", "text/plain", b("one"), null, writer);
        dms.attach("demo.thing", "1", "cv.txt", "text/plain", b("two"), "replaced", writer);   // same name = new version
        List<Map<String, Object>> l = dms.list("demo.thing", "1", writer);
        assertEquals(1, l.size());
        assertEquals(2L, l.get(0).get("version"));
        assertEquals(1, dms.count("demo.thing", "1"));
        assertThrows(PlatformException.Forbidden.class, () -> dms.list("demo.thing", "1", other));
        assertThrows(PlatformException.Forbidden.class, () -> dms.attach("demo.thing", "1", "x.txt", "text/plain", b("x"), null, other));
        String number = (String) l.get(0).get("number");
        assertThrows(PlatformException.NotFound.class, () -> dms.download("demo.thing", "2", number, null, writer), "wrong object");
        assertEquals("two", new String(Base64.getDecoder().decode((String) dms.download("demo.thing", "1", number, null, writer).get("base64")), StandardCharsets.UTF_8));
        dms.remove("demo.thing", "1", number, writer);
        assertEquals(0, dms.count("demo.thing", "1"));
        assertFalse(dms.documents(null, null, manager).stream().anyMatch(m -> number.equals(m.get("number"))), "attachments never show in the folder lists");
    }
}
