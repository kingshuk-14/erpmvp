package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.sd.internal.service.CustomerPortalService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The customer portal api: only the permissions {@code sd.portal.*}, which no internal role holds; every row is the caller's own customer's (see {@link CustomerPortalService}). */
@RestController
@RequestMapping("/api/sd/portal")
public class CustomerPortalController {
    private final CustomerPortalService portal;

    public CustomerPortalController(CustomerPortalService portal) { this.portal = portal; }

    public record TicketBody(String subject, String description, String priority) {}
    public record ReplyBody(String text) {}

    @GetMapping("/me")
    @RequirePermission(SdExt.PORTAL_ACCESS)
    public Map<String, Object> me() { return portal.me(CurrentUser.require()); }

    @GetMapping("/orders")
    @RequirePermission(SdExt.PORTAL_ORDERS)
    public List<Map<String, Object>> orders() { return portal.orders(CurrentUser.require()); }

    @GetMapping("/orders/{number}")
    @RequirePermission(SdExt.PORTAL_ORDERS)
    public Map<String, Object> order(@PathVariable("number") String number) { return portal.orderDetail(CurrentUser.require(), number); }

    @GetMapping("/account")
    @RequirePermission(SdExt.PORTAL_ACCOUNT)
    public Map<String, Object> account() { return portal.account(CurrentUser.require()); }

    @GetMapping("/tickets")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    public List<Map<String, Object>> tickets() { return portal.tickets(CurrentUser.require()); }

    @GetMapping("/tickets/{number}")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    public Map<String, Object> ticket(@PathVariable("number") String number) { return portal.ticket(CurrentUser.require(), number); }

    @PostMapping("/tickets")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> raise(@RequestBody TicketBody b) { return portal.raiseTicket(CurrentUser.require(), b.subject(), b.description(), b.priority()); }

    @PostMapping("/tickets/{number}/reply")
    @RequirePermission(SdExt.PORTAL_TICKETS)
    public Map<String, Object> reply(@PathVariable("number") String number, @RequestBody ReplyBody b) { return portal.replyTicket(CurrentUser.require(), number, b.text()); }
}
