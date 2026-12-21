package com.alphaxine.alphavyne.platform.events.internal;

import com.alphaxine.alphavyne.platform.events.api.EventsW2Permissions;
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

/** Inbound integration (PLATFORM-112). */
@RestController
@RequestMapping("/api/events/inbound")
public class InboundController {
    public record Message(String messageId, String companyCode, Map<String, Object> payload) {}
    public record Note(String note) {}

    private final InboundService inbound;

    public InboundController(InboundService inbound) { this.inbound = inbound; }

    /** A partner posts a message; it is stored, then processed, and the answer says which. A repeated message id is not processed twice. */
    @PostMapping("/{channel}")
    @RequirePermission(EventsW2Permissions.INBOUND_POST)
    public Map<String, Object> post(@PathVariable("channel") String channel, @RequestBody Message m) {
        InboundService.Receipt r = inbound.receive(channel, m.messageId(), m.companyCode(), m.payload(), CurrentUser.require());
        if (r.duplicate()) return Map.of("id", r.id(), "status", r.status(), "duplicate", true);
        Map<String, Object> done = inbound.process(r.id(), CurrentUser.require());
        return Map.of("id", r.id(), "status", done.get("status"), "duplicate", false);
    }

    @GetMapping("")
    @RequirePermission(EventsW2Permissions.INBOUND_READ)
    public Map<String, Object> list(@RequestParam(name = "status", required = false) String status, @RequestParam(name = "channel", required = false) String channel) {
        return Map.of("enabled", inbound.enabled(), "messages", inbound.list(status, channel));
    }

    @PostMapping("/messages/{id}/reprocess")
    @RequirePermission(EventsW2Permissions.INBOUND_MANAGE)
    public Map<String, Object> reprocess(@PathVariable("id") String id) { return inbound.process(id, CurrentUser.require()); }

    @PostMapping("/messages/{id}/set-aside")
    @RequirePermission(EventsW2Permissions.INBOUND_MANAGE)
    public Map<String, Object> setAside(@PathVariable("id") String id, @RequestBody Note b) { return inbound.setAside(id, b.note(), CurrentUser.require()); }
}
