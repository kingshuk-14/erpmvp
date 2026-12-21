package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.internal.service.CustomerPortalService;
import com.alphaxine.alphavyne.sd.internal.service.PortalAccess;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The customer portal api (WP-13: behind sd.portal.enabled, the customer allow-list and rate limits; no attachments): only the permissions {@code sd.portal.*}, which no internal role holds; every row is the caller's own customer's (see {@link CustomerPortalService}). */
@RestController
@RequestMapping("/api/sd/portal")
public class CustomerPortalController {
    private final CustomerPortalService portal;
    private final PortalAccess access;

    public CustomerPortalController(CustomerPortalService portal, PortalAccess access) { this.portal = portal; this.access = access; }

    /** Every call: flag, then the rate limits per login and per client address (429). There is deliberately no upload or attachment endpoint (A-611). */
    private Principal guard(String forwardedFor) {
        access.requireEnabled();
        Principal p = CurrentUser.require();
        access.throttle(p.username(), access.clientOf(forwardedFor));
        return p;
    }

    public record TicketBody(String subject, String description, String priority) {}
    public record ReplyBody(String text) {}

    @GetMapping("/me")
    @RequirePermission(SdExt.PORTAL_ACCESS)
    public Map<String, Object> me(@RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.me(guard(fwd)); }

    @GetMapping("/orders")
    @RequirePermission(SdExt.PORTAL_ORDERS)
    public List<Map<String, Object>> orders(@RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.orders(guard(fwd)); }

    @GetMapping("/orders/{number}")
    @RequirePermission(SdExt.PORTAL_ORDERS)
    public Map<String, Object> order(@PathVariable("number") String number, @RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.orderDetail(guard(fwd), number); }

    @GetMapping("/account")
    @RequirePermission(SdExt.PORTAL_ACCOUNT)
    public Map<String, Object> account(@RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.account(guard(fwd)); }

    @GetMapping("/tickets")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    public List<Map<String, Object>> tickets(@RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.tickets(guard(fwd)); }

    @GetMapping("/tickets/{number}")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    public Map<String, Object> ticket(@PathVariable("number") String number, @RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.ticket(guard(fwd), number); }

    @PostMapping("/tickets")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> raise(@RequestBody TicketBody b, @RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.raiseTicket(guard(fwd), b.subject(), b.description(), b.priority()); }

    @PostMapping("/tickets/{number}/reply")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    public Map<String, Object> reply(@PathVariable("number") String number, @RequestBody ReplyBody b, @RequestHeader(name = "X-Forwarded-For", required = false) String fwd) { return portal.replyTicket(guard(fwd), number, b.text()); }
}
