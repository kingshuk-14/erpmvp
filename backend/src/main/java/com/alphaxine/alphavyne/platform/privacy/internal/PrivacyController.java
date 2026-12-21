package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.privacy.api.PrivacyPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin Console > Data protection: retention run, personal-data inventory, data-subject lookup and erasure. */
@RestController
@RequestMapping("/api/privacy")
public class PrivacyController {
    public record Subject(String subject) {}

    private final RetentionService retention;
    private final PrivacyService privacy;

    private final ReadLogService readlog;
    private final LegalHoldService holds;

    public PrivacyController(RetentionService retention, PrivacyService privacy, ReadLogService readlog, LegalHoldService holds) { this.retention = retention; this.privacy = privacy; this.readlog = readlog; this.holds = holds; }

    public record NewHold(String subject, String caseRef, String reason) {}

    @GetMapping("/holds")
    @RequirePermission(PrivacyPermissions.HOLD_READ)
    public List<LegalHoldService.View> holds(@RequestParam(name = "status", required = false) String status) { return holds.list(status); }

    @PostMapping("/holds")
    @RequirePermission(PrivacyPermissions.HOLD_MANAGE)
    public LegalHoldService.View place(@RequestBody NewHold b) { return holds.place(b.subject(), b.caseRef(), b.reason(), CurrentUser.require()); }

    @PostMapping("/holds/{id}/lift")
    @RequirePermission(PrivacyPermissions.HOLD_MANAGE)
    public LegalHoldService.View lift(@org.springframework.web.bind.annotation.PathVariable("id") String id) { return holds.lift(id, CurrentUser.require()); }

    public record Review(boolean ok, String note) {}

    /** Read-access log (PLATFORM-043 / HCM-025): who viewed sensitive records. Empty while privacy.readlog.enabled is off. */
    @GetMapping("/readlog")
    @RequirePermission(PrivacyPermissions.READLOG_READ)
    public Map<String, Object> readlog(@RequestParam(name = "actor", required = false) String actor, @RequestParam(name = "object", required = false) String object,
                                       @RequestParam(name = "status", required = false) String status, @RequestParam(name = "days", required = false) Integer days) {
        return Map.of("enabled", readlog.enabled(), "entries", readlog.entries(actor, object, status, 500), "readers", readlog.summary(days == null ? 30 : days));
    }

    @PostMapping("/readlog/{id}/review")
    @RequirePermission(PrivacyPermissions.READLOG_REVIEW)
    public Map<String, Object> review(@org.springframework.web.bind.annotation.PathVariable("id") String id, @RequestBody Review body) { readlog.review(id, body.ok(), body.note(), CurrentUser.require()); return Map.of("reviewed", id); }

    @GetMapping("/retention")
    @RequirePermission(PrivacyPermissions.RETENTION_READ)
    public Map<String, Object> retention() { return Map.of("enabled", retention.enabled(), "lines", retention.preview()); }

    @PostMapping("/retention/run")
    @RequirePermission(PrivacyPermissions.RETENTION_RUN)
    public List<RetentionService.Line> run() { return retention.run(CurrentUser.username()); }

    @GetMapping("/inventory")
    @RequirePermission(PrivacyPermissions.INVENTORY_READ)
    public List<PrivacyService.InventoryRow> inventory() { return privacy.inventory(); }

    @GetMapping("/subject")
    @RequirePermission(PrivacyPermissions.SUBJECT_READ)
    public Map<String, Object> subject(@RequestParam("subject") String subject) { return privacy.access(subject, CurrentUser.require()); }

    @PostMapping("/subject/erase")
    @RequirePermission(PrivacyPermissions.SUBJECT_ERASE)
    public Map<String, Object> erase(@RequestBody Subject body) { return privacy.erase(body.subject(), CurrentUser.require()); }
}
