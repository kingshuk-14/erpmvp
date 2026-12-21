package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.documents.api.DocumentPermissions;
import com.alphaxine.alphavyne.platform.documents.api.OutputArchiveApi;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Reading the archive of issued output (PLATFORM-057). There is no endpoint that changes or removes an item; modules archive through {@link OutputArchiveApi}. */
@RestController
@RequestMapping("/api/documents/archive")
public class OutputArchiveController {
    private final OutputArchive archive;
    private final AuditLog audit;

    public OutputArchiveController(OutputArchive archive, AuditLog audit) { this.archive = archive; this.audit = audit; }

    @GetMapping("")
    @RequirePermission(DocumentPermissions.ARCHIVE_READ)
    public Map<String, Object> list(@RequestParam(name = "outputType", required = false) String outputType, @RequestParam(name = "ref", required = false) String ref) {
        List<OutputArchiveApi.Item> items = ref != null && !ref.isBlank() && outputType != null && !outputType.isBlank() ? archive.list(outputType.trim(), ref.trim()) : archive.recent(outputType, 200);
        return Map.of("enabled", archive.enabled(), "items", items);
    }

    @GetMapping("/download")
    @RequirePermission(DocumentPermissions.ARCHIVE_READ)
    public Map<String, Object> download(@RequestParam("number") String number) {
        byte[] b = archive.content(number);
        audit.record(AuditEvent.of(CurrentUser.require().username(), DmsService.MODULE, "OUTPUT_ARCHIVE_DOWNLOADED", "archive_item", number));
        String fn = number.replaceAll("[^A-Za-z0-9._-]", "_") + ".pdf";
        return Map.of("number", number, "filename", fn, "contentType", "application/pdf", "base64", Base64.getEncoder().encodeToString(b));
    }

    @PostMapping("/verify")
    @RequirePermission(DocumentPermissions.ARCHIVE_READ)
    public Map<String, Object> verify(@RequestParam("number") String number) { return Map.of("number", number, "intact", archive.verify(number)); }
}
