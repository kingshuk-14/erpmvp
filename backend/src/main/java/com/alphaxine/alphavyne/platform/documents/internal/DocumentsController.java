package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Document store (PLATFORM-096): folders, documents, versions, check-out; and generic file attachments (guarded by the owner of the object). Files travel as base64 in JSON. */
@RestController
@RequestMapping("/api/documents")
public class DocumentsController {
    public record FolderBody(String parent, String name, String accessPermission, String description) {}

    public record FileBody(String folder, String name, String filename, String contentType, String base64, String note) {}

    private final DmsService dms;

    public DocumentsController(DmsService dms) { this.dms = dms; }

    static byte[] decode(String b64) {
        if (b64 == null || b64.isBlank()) throw new PlatformException.Invalid("The file content is missing.");
        try { return Base64.getDecoder().decode(b64.replaceAll("\\s", "")); }
        catch (IllegalArgumentException e) { throw new PlatformException.Invalid("The file content is not valid base64."); }
    }

    @GetMapping("/dms/status")
    @RequirePermission(DocumentPermissions.DMS_READ)
    public Map<String, Object> status() { return Map.of("enabled", dms.enabled()); }

    @GetMapping("/dms/folders")
    @RequirePermission(DocumentPermissions.DMS_READ)
    public List<Map<String, Object>> folders() { return dms.folders(CurrentUser.require()); }

    @PostMapping("/dms/folders")
    @RequirePermission(DocumentPermissions.DMS_MANAGE)
    public Map<String, Object> createFolder(@RequestBody FolderBody b) { return dms.createFolder(b.parent(), b.name(), b.accessPermission(), b.description(), CurrentUser.require()); }

    @PostMapping("/dms/folders/remove")
    @RequirePermission(DocumentPermissions.DMS_MANAGE)
    public Map<String, Object> removeFolder(@RequestParam("path") String path) { dms.removeFolder(path, CurrentUser.require()); return Map.of("removed", path); }

    @GetMapping("/dms/documents")
    @RequirePermission(DocumentPermissions.DMS_READ)
    public List<Map<String, Object>> documents(@RequestParam(name = "folder", required = false) String folder, @RequestParam(name = "q", required = false) String q) { return dms.documents(folder, q, CurrentUser.require()); }

    @PostMapping("/dms/documents")
    @RequirePermission(DocumentPermissions.DMS_WRITE)
    public Map<String, Object> upload(@RequestBody FileBody b) { return dms.upload(b.folder(), b.name(), b.filename(), b.contentType(), decode(b.base64()), b.note(), CurrentUser.require()); }

    @PostMapping("/dms/documents/{number}/versions")
    @RequirePermission(DocumentPermissions.DMS_WRITE)
    public Map<String, Object> newVersion(@PathVariable("number") String number, @RequestBody FileBody b) { return dms.newVersion(number, b.filename(), b.contentType(), decode(b.base64()), b.note(), CurrentUser.require()); }

    @GetMapping("/dms/documents/{number}/versions")
    @RequirePermission(DocumentPermissions.DMS_READ)
    public List<Map<String, Object>> versions(@PathVariable("number") String number) { return dms.versions(number, CurrentUser.require()); }

    @GetMapping("/dms/documents/{number}/download")
    @RequirePermission(DocumentPermissions.DMS_READ)
    public Map<String, Object> download(@PathVariable("number") String number, @RequestParam(name = "version", required = false) Integer version) { return dms.download(number, version, CurrentUser.require()); }

    @PostMapping("/dms/documents/{number}/checkout")
    @RequirePermission(DocumentPermissions.DMS_WRITE)
    public Map<String, Object> checkOut(@PathVariable("number") String number) { return dms.checkOut(number, CurrentUser.require()); }

    @PostMapping("/dms/documents/{number}/checkout/cancel")
    @RequirePermission(DocumentPermissions.DMS_WRITE)
    public Map<String, Object> cancelCheckOut(@PathVariable("number") String number) { return dms.cancelCheckOut(number, CurrentUser.require()); }

    @PostMapping("/dms/documents/{number}/checkin")
    @RequirePermission(DocumentPermissions.DMS_WRITE)
    public Map<String, Object> checkIn(@PathVariable("number") String number, @RequestBody FileBody b) { return dms.checkInWithVersion(number, b.filename(), b.contentType(), decode(b.base64()), b.note(), CurrentUser.require()); }

    @DeleteMapping("/dms/documents/{number}")
    @RequirePermission(DocumentPermissions.DMS_WRITE)
    public Map<String, Object> remove(@PathVariable("number") String number) { dms.removeDocument(number, CurrentUser.require()); return Map.of("removed", number); }

    @PostMapping("/dms/documents/{number}/restore")
    @RequirePermission(DocumentPermissions.DMS_MANAGE)
    public Map<String, Object> restore(@PathVariable("number") String number) { dms.restoreDocument(number, CurrentUser.require()); return Map.of("restored", number); }

    // ---- generic attachments (the owner module's guard decides) -----------------------------------------------------------------------

    @GetMapping("/attachments/{refType}/{refId}")
    @RequirePermission(DocumentPermissions.ATTACH_USE)
    public List<Map<String, Object>> attachments(@PathVariable("refType") String refType, @PathVariable("refId") String refId) { return dms.list(refType, refId, CurrentUser.require()); }

    @PostMapping("/attachments/{refType}/{refId}")
    @RequirePermission(DocumentPermissions.ATTACH_USE)
    public Map<String, Object> attach(@PathVariable("refType") String refType, @PathVariable("refId") String refId, @RequestBody FileBody b) {
        return dms.attach(refType, refId, b.filename(), b.contentType(), decode(b.base64()), b.note(), CurrentUser.require());
    }

    @GetMapping("/attachments/{refType}/{refId}/{number}")
    @RequirePermission(DocumentPermissions.ATTACH_USE)
    public Map<String, Object> attachment(@PathVariable("refType") String refType, @PathVariable("refId") String refId, @PathVariable("number") String number,
                                          @RequestParam(name = "version", required = false) Integer version) { return dms.download(refType, refId, number, version, CurrentUser.require()); }

    @DeleteMapping("/attachments/{refType}/{refId}/{number}")
    @RequirePermission(DocumentPermissions.ATTACH_USE)
    public Map<String, Object> removeAttachment(@PathVariable("refType") String refType, @PathVariable("refId") String refId, @PathVariable("number") String number) {
        dms.remove(refType, refId, number, CurrentUser.require()); return Map.of("removed", number);
    }
}
