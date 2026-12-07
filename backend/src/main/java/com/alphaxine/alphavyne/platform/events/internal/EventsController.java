package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.events.api.EventPermissions;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/events")
public class EventsController {
    private final OutboxService outbox;

    public EventsController(OutboxService outbox) { this.outbox = outbox; }

    @GetMapping("/outbox")
    @RequirePermission(EventPermissions.OUTBOX_READ)
    public List<Doc> list(@RequestParam(name = "status", required = false) String status) { return outbox.list(status, 200); }

    @PostMapping("/dispatch")
    @RequirePermission(EventPermissions.OUTBOX_DISPATCH)
    public OutboxService.Result dispatch() { return outbox.dispatch(500); }

    @PostMapping("/retry-dead")
    @RequirePermission(EventPermissions.OUTBOX_DISPATCH)
    public Map<String, Object> retry() { return Map.of("requeued", outbox.retryDead()); }
}
