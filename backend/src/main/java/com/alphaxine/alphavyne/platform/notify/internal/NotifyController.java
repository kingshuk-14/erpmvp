package com.alphaxine.alphavyne.platform.notify.internal;

import com.alphaxine.alphavyne.platform.notify.api.NotifyPermissions;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** My notifications (the bell in the shell bar) and the admin's template preview and message log. Templates and rules are maintained under Module configuration. */
@RestController
@RequestMapping("/api/notify")
public class NotifyController {
    public record PreviewRequest(String family, String language, Map<String, Object> sample) {}

    private final NotifyService service;
    private final OutputDetermination output;

    public NotifyController(NotifyService service, OutputDetermination output) { this.service = service; this.output = output; }

    /** PLATFORM-055: the outputs a document gets for its type, company and partner country. */
    @GetMapping("/output")
    @RequirePermission(NotifyPermissions.OUTPUT_RESOLVE)
    public List<Map<String, Object>> output(@RequestParam("docType") String docType, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "country", required = false) String country) {
        return output.resolve(docType, company, country);
    }

    @GetMapping("/mine")
    @RequirePermission(NotifyPermissions.INBOX_READ)
    public List<NotifyService.View> mine(@RequestParam(name = "unread", required = false) Boolean unread) { return service.mine(CurrentUser.require(), Boolean.TRUE.equals(unread)); }

    @GetMapping("/mine/count")
    @RequirePermission(NotifyPermissions.INBOX_READ)
    public Map<String, Object> count() { return Map.of("unread", service.unread(CurrentUser.require()), "enabled", service.enabled()); }

    @PostMapping("/mine/{id}/read")
    @RequirePermission(NotifyPermissions.INBOX_READ)
    public Map<String, Object> read(@PathVariable("id") String id) { return Map.of("marked", service.markRead(CurrentUser.require(), id)); }

    @PostMapping("/mine/read-all")
    @RequirePermission(NotifyPermissions.INBOX_READ)
    public Map<String, Object> readAll() { return Map.of("marked", service.markAllRead(CurrentUser.require())); }

    @PostMapping("/preview")
    @RequirePermission(NotifyPermissions.TEMPLATE_PREVIEW)
    public Map<String, Object> preview(@RequestBody PreviewRequest body) { return service.preview(body.family(), body.language(), body.sample(), CurrentUser.require()); }

    @GetMapping("/log")
    @RequirePermission(NotifyPermissions.LOG_READ)
    public List<NotifyService.View> log() { return service.log(200); }
}
