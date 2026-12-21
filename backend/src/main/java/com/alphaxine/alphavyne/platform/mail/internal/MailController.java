package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.mail.api.MailPermissions;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.mail.internal.MailStore.Row;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Mail delivery log: what was sent, what failed and why, retry. The message text and attachment are never returned. */
@RestController
@RequestMapping("/api/mail")
public class MailController {
    public record DeliveryView(long id, String docType, List<String> recipients, String subject, String status, String reason, boolean retryable, String provider, String providerMessageId,
                               String sender, String origin, String relatedKind, String relatedNumber, String requestedBy, String createdAt, String lastAttemptAt, int attempts, boolean bodyRetained) {
        static DeliveryView of(Row r) {
            boolean can = !MailStore.SENT.equals(r.status()) && r.retryable() && r.bodyRetained();
            return new DeliveryView(r.id(), r.docType(), r.to(), r.subject(), r.status(), r.reason(), can, r.provider(), r.providerMessageId(), r.sender(), r.origin(), r.relatedKind(), r.relatedNumber(),
                    r.requestedBy(), r.createdAt().toString(), r.lastAttemptAt().toString(), r.attempts(), r.bodyRetained());
        }
    }

    public record RetryResult(MailResult result, DeliveryView delivery) {}

    public record TestRequest(String docType, String to) {}

    private final MailService service;

    public MailController(MailService service) { this.service = service; }

    @GetMapping("/status")
    @RequirePermission(MailPermissions.LOG_READ)
    public Map<String, Object> status() { return service.status(); }

    @GetMapping("/deliveries")
    @RequirePermission(MailPermissions.LOG_READ)
    public List<DeliveryView> deliveries(@RequestParam(name = "status", required = false) String status, @RequestParam(name = "docType", required = false) String docType,
                                         @RequestParam(name = "limit", required = false) Integer limit) {
        return service.list(status, docType, limit == null ? 100 : limit).stream().map(DeliveryView::of).toList();
    }

    @GetMapping("/deliveries/{id}")
    @RequirePermission(MailPermissions.LOG_READ)
    public DeliveryView delivery(@PathVariable("id") long id) { return DeliveryView.of(service.get(id)); }

    /** A person sends a test message to check the configuration; it is logged like any other (related kind TEST). */
    @PostMapping("/test")
    @RequirePermission(MailPermissions.TEST_SEND)
    public RetryResult test(@org.springframework.web.bind.annotation.RequestBody TestRequest body) {
        MailResult r = service.test(body.docType(), body.to(), CurrentUser.require());
        return new RetryResult(r, r.deliveryId() == 0 ? null : DeliveryView.of(service.get(r.deliveryId())));
    }

    @PostMapping("/deliveries/{id}/retry")
    @RequirePermission(MailPermissions.LOG_RETRY)
    public RetryResult retry(@PathVariable("id") long id) {
        MailResult r = service.retry(id, CurrentUser.require());
        return new RetryResult(r, DeliveryView.of(service.get(id)));
    }
}
