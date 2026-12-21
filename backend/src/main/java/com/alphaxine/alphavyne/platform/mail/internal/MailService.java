package com.alphaxine.alphavyne.platform.mail.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest.Attachment;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest.Origin;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.mail.internal.MailStore.Row;
import com.alphaxine.alphavyne.platform.mail.internal.MailTransport.MailTransportException;
import com.alphaxine.alphavyne.platform.mail.internal.MailTransport.Outgoing;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Service;

/**
 * The transactional e-mail channel. Rules (WP-08, spec section 2): mail.enabled defaults to false (then send() answers NOT_ENABLED and nothing changes anywhere); fail closed
 * (no sender identity, no internal domain list, an unresolvable secret, an invalid address: refused and logged, never guessed); unattended callers reach internal addresses only;
 * the log row is written after the attempt in its own transaction, so a crash between the provider's acceptance and the log write can leave a sent message unlogged (documented,
 * the idempotency key protects the normal retry). The daily cap is checked against the log without a lock, so concurrent sends on several replicas can overshoot it slightly.
 */
@Service
public class MailService implements MailApi, DocumentMailChannel {
    static final int MAX_RECIPIENTS = 20, MAX_SUBJECT = 300, MAX_BODY = 1_000_000;
    private final MailStore store;
    private final MailLog log;
    private final ConfigApi config;
    private final List<MailTransport> transports;
    private final AuditLog audit;
    private final Clock clock;
    private final AtomicReference<Instant> lastPurge = new AtomicReference<>(Instant.EPOCH);

    public MailService(MailStore store, MailLog log, ConfigApi config, List<MailTransport> transports, AuditLog audit, Clock clock) {
        this.store = store; this.log = log; this.config = config; this.transports = transports; this.audit = audit; this.clock = clock;
    }

    @Override public boolean enabled() { return config.bool(MailConfigKeys.ENABLED, null); }

    @Override
    public MailResult send(MailRequest request) {
        MailSettings s = MailSettings.read(config);
        if (!s.enabled()) return new MailResult(0, MailResult.NOT_ENABLED, "", "The e-mail channel is switched off (mail.enabled).", false);
        purgeIfDue(s);
        return deliver(null, request, s);
    }

    @Override
    public MailResult send(DocumentMail m, Principal by) {
        if (by == null || by.username() == null || by.username().isBlank()) throw new PlatformException.Forbidden("A document is only e-mailed when a person presses send.");
        String key = m.resend() ? "" : m.docType() + "|" + m.relatedKind() + "|" + m.relatedNumber();
        Attachment a = m.content() == null ? null : new Attachment(m.fileName(), m.contentType(), m.content());
        return send(MailRequest.byPerson(m.docType(), m.to(), m.subject(), m.body(), m.relatedKind(), m.relatedNumber(), by.username(), a, key));
    }

    /** A person sends a test message to check the configuration. Logged like any message. */
    public MailResult test(String docType, String to, Principal by) {
        if (!enabled()) throw new PlatformException.Conflict("The e-mail channel is switched off (mail.enabled); switch it on first.");
        return send(MailRequest.byPerson(docType == null ? "" : docType, List.of(to == null ? "" : to.trim()), "AlphaVyne mail test", "This is a test message sent from the AlphaVyne Admin Console by " + by.username() + ". No action is needed.", "TEST", "", by.username(), null, ""));
    }

    /** A person pressing retry in the delivery log. */
    public MailResult retry(long id, Principal by) {
        MailSettings s = MailSettings.read(config);
        if (!s.enabled()) throw new PlatformException.Conflict("The e-mail channel is switched off (mail.enabled); nothing can be retried.");
        Row r = store.find(id).orElseThrow(() -> new PlatformException.NotFound("Delivery " + id + " does not exist."));
        if (MailStore.SENT.equals(r.status())) throw new PlatformException.Conflict("Delivery " + id + " was sent; there is nothing to retry.");
        if (!r.retryable()) throw new PlatformException.Conflict("Delivery " + id + " was refused by policy (" + r.reason() + "); correct the cause and send again from the document.");
        if (!r.bodyRetained()) throw new PlatformException.Conflict("The message text is no longer kept (mail.body_retention_days); send it again from the document.");
        if (!log.claimRetry(id, r.attempts(), Instant.now(clock))) throw new PlatformException.Conflict("Delivery " + id + " was retried by somebody else a moment ago; reload the log.");
        Row claimed = store.find(id).orElse(r);
        MailRequest req = new MailRequest(claimed.docType(), claimed.to(), claimed.subject(), claimed.body(), claimed.relatedKind(), claimed.relatedNumber(),
                Origin.PERSON.name().equals(claimed.origin()) ? by.username() : claimed.requestedBy(), Origin.valueOf(claimed.origin()),
                claimed.attachment() == null ? null : new Attachment(claimed.attachmentName(), claimed.attachmentType(), claimed.attachment()), "");
        MailResult res = deliver(claimed, req, s);
        audit.record(AuditEvent.of(by.username(), "mail", "MAIL_RETRY", "DELIVERY", String.valueOf(id)).withDetail(claimed.docType() + " " + claimed.relatedKind() + " " + claimed.relatedNumber() + " -> " + res.status()));
        return res;
    }

    private MailResult deliver(Row existing, MailRequest req, MailSettings s) {
        Instant now = Instant.now(clock);
        if (existing == null && !req.idempotencyKey().isBlank()) {
            var prior = store.sentByKey(req.idempotencyKey());
            if (prior.isPresent()) return new MailResult(prior.get().id(), MailResult.SENT, prior.get().providerMessageId(), "Already sent earlier; not sent again.", false);
        }
        String refusal = null; boolean refusalRetryable = false;
        MailAddress.Identity from = MailAddress.identity(MailDocTypes.known(req.docType()) ? config.string(MailDocTypes.senderKey(req.docType()), null) : null).orElse(null);
        String replyTo = "";
        LinkedHashSet<String> to = new LinkedHashSet<>();
        for (String a : req.to()) if (a != null) to.add(a.trim());
        if (!MailDocTypes.known(req.docType())) refusal = "Unknown document type " + req.docType() + ".";
        else if (to.isEmpty()) refusal = "No recipient.";
        else if (to.size() > MAX_RECIPIENTS) refusal = "More than " + MAX_RECIPIENTS + " recipients.";
        else if (to.stream().anyMatch(a -> !MailAddress.valid(a))) refusal = "A recipient address is not valid.";
        else if (req.subject().isBlank() || req.subject().length() > MAX_SUBJECT) refusal = "The subject is empty or longer than " + MAX_SUBJECT + " characters.";
        else if (req.body().length() > MAX_BODY) refusal = "The message text is too long.";
        else if (req.attachment() != null && (req.attachment().content() == null || req.attachment().content().length == 0 || req.attachment().fileName() == null || req.attachment().fileName().isBlank())) refusal = "The attachment has no name or no content.";
        else if (req.attachment() != null && req.attachment().content().length > s.maxAttachment()) refusal = "The attachment is larger than mail.max_attachment_bytes.";
        else if (req.origin() == Origin.PERSON && (req.requestedBy() == null || req.requestedBy().isBlank() || "system".equals(req.requestedBy()))) refusal = "No person pressed send for this message.";
        else if (req.origin() == Origin.INTERNAL_JOB && req.attachment() != null) refusal = "Unattended mail carries no attachment.";
        else if (req.origin() == Origin.INTERNAL_JOB && s.internalDomains().isEmpty()) refusal = "Unattended mail is refused until mail.internal_domains lists your own domains.";
        else if (req.origin() == Origin.INTERNAL_JOB && to.stream().anyMatch(a -> !s.internalDomains().contains(MailAddress.domain(a)))) refusal = "Unattended mail may only go to addresses in mail.internal_domains; nothing leaves the company without a person pressing send.";
        if (refusal == null) {
            refusalRetryable = true;
            String rt = config.string(MailDocTypes.replyToKey(req.docType()), null);
            if (from == null) refusal = "No valid sender identity is configured for " + req.docType() + " (" + MailDocTypes.senderKey(req.docType()) + ").";
            else if (MailAddress.placeholderDomain(from.address())) refusal = "The sender domain of " + req.docType() + " mail is still the placeholder (" + from.address() + "): set " + MailDocTypes.senderKey(req.docType()) + " to the company's own domain first.";
            else if (rt != null && !rt.isBlank() && !MailAddress.valid(rt.trim())) refusal = "The reply-to address of " + req.docType() + " is not valid.";
            else if (rt != null && !rt.isBlank() && MailAddress.noReply(rt.trim())) refusal = "The reply-to address of " + req.docType() + " mail (" + MailDocTypes.replyToKey(req.docType()) + ") must be a monitored human mailbox, not a no-reply address.";
            else if (rt != null && !rt.isBlank() && MailAddress.placeholderDomain(rt.trim())) refusal = "The reply-to domain of " + req.docType() + " mail is still the placeholder: set " + MailDocTypes.replyToKey(req.docType()) + " to a monitored human mailbox first.";
            else if ((rt == null || rt.isBlank()) && config.bool(MailConfigKeys.REQUIRE_REPLY_TO, null)) refusal = "No reply-to address is configured for " + req.docType() + " mail (" + MailDocTypes.replyToKey(req.docType()) + "): replies must reach a monitored human mailbox.";
            else if (rt != null) replyTo = rt.trim();
        }
        MailTransport transport = refusal != null ? null : transports.stream().filter(t -> t.name().equals(s.transport())).findFirst().orElse(null);
        if (refusal == null && transport == null) refusal = "mail.transport '" + s.transport() + "' is not a known transport.";
        if (refusal == null) {
            List<String> problems = transport.configProblems(s);
            if (!problems.isEmpty()) refusal = "E-mail is not configured: " + String.join("; ", problems) + ".";
        }
        if (refusal == null) {
            LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
            long sent = store.sentBetween(day.atStartOfDay().toInstant(ZoneOffset.UTC), day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
            if (sent >= s.dailyCap()) refusal = "The daily cap of " + s.dailyCap() + " messages is reached; retry tomorrow or raise mail.daily_cap.";
        }
        String senderDisplay = from == null ? "" : from.display();
        if (refusal != null) return record(existing, req, new ArrayList<>(to), MailStore.SUPPRESSED, refusal, refusalRetryable, "", "", senderDisplay, replyTo, s, now);
        Outgoing out = new Outgoing(from.name(), from.address(), replyTo, new ArrayList<>(to), req.subject().replaceAll("[\\r\\n]+", " ").trim(), req.body(), req.attachment(), UUID.randomUUID() + "@" + MailAddress.domain(from.address()));
        try {
            String id = transport.send(s, out);
            return record(existing, req, new ArrayList<>(to), MailStore.SENT, "", false, transport.name(), id, senderDisplay, replyTo, s, now);
        } catch (MailTransportException e) {
            return record(existing, req, new ArrayList<>(to), MailStore.FAILED, safe(e.getMessage()), true, transport.name(), "", senderDisplay, replyTo, s, now);
        } catch (RuntimeException e) {
            return record(existing, req, new ArrayList<>(to), MailStore.FAILED, "Unexpected error: " + e.getClass().getSimpleName(), true, transport.name(), "", senderDisplay, replyTo, s, now);
        }
    }

    private static String safe(String m) {
        String t = m == null ? "" : m.replaceAll("[\\r\\n]+", " ");
        return t.length() > 500 ? t.substring(0, 500) : t;
    }

    private MailResult record(Row existing, MailRequest req, List<String> to, String status, String reason, boolean retryable, String provider, String providerId, String sender, String replyTo, MailSettings s, Instant now) {
        long id;
        if (existing == null) {
            boolean keep = s.retentionDays() > 0;
            Attachment a = keep ? req.attachment() : null;
            Row r = new Row(0, MailDocTypes.known(req.docType()) ? req.docType() : "UNKNOWN", to, req.subject().length() > MAX_SUBJECT ? req.subject().substring(0, MAX_SUBJECT) : req.subject(), status, reason, retryable, provider, providerId, sender, replyTo,
                    req.origin().name(), req.relatedKind(), req.relatedNumber(), req.idempotencyKey(), req.requestedBy() == null ? "" : req.requestedBy(), now, now, 1, keep ? req.body() : null,
                    a == null ? "" : a.fileName(), a == null ? "" : String.valueOf(a.contentType()), a == null ? null : a.content(), null);
            id = log.insert(r);
        } else {
            log.update(existing.outcome(status, reason, retryable, provider, providerId, sender, replyTo, req.requestedBy() == null ? "" : req.requestedBy(), now));
            id = existing.id();
        }
        if (req.origin() == Origin.PERSON) audit.record(AuditEvent.of(req.requestedBy(), "mail", "MAIL_" + status, "DELIVERY", String.valueOf(id)).withDetail(req.docType() + " " + req.relatedKind() + " " + req.relatedNumber() + (reason.isEmpty() ? "" : ": " + reason)));
        return new MailResult(id, status, providerId, reason, retryable);
    }

    private void purgeIfDue(MailSettings s) {
        Instant now = Instant.now(clock), last = lastPurge.get();
        if (Duration.between(last, now).compareTo(Duration.ofHours(1)) < 0 || !lastPurge.compareAndSet(last, now)) return;
        purge();
    }

    /** Clears bodies and attachments older than mail.body_retention_days (what the retention job and every hour of sending do). */
    public int purge() {
        long days = Math.max(0, config.number(MailConfigKeys.RETENTION_DAYS, null));
        Instant now = Instant.now(clock);
        return log.purge(now.minus(Duration.ofDays(days)), now);
    }

    // ---- read side for the controller ----

    public List<Row> list(String status, String docType, int limit) { return store.list(status, docType, Math.max(1, Math.min(limit, 500))); }

    public Row get(long id) { return store.find(id).orElseThrow(() -> new PlatformException.NotFound("Delivery " + id + " does not exist.")); }

    public Map<String, Object> status() {
        MailSettings s = MailSettings.read(config);
        Instant now = Instant.now(clock);
        LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", s.enabled()); out.put("transport", s.transport()); out.put("dailyCap", s.dailyCap()); out.put("retentionDays", s.retentionDays());
        out.put("sentToday", store.sentBetween(day.atStartOfDay().toInstant(ZoneOffset.UTC), day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)));
        List<String> problems = new ArrayList<>();
        Map<String, Boolean> senders = new LinkedHashMap<>();
        for (String t : MailDocTypes.ALL) senders.put(t, MailAddress.identity(config.string(MailDocTypes.senderKey(t), null)).isPresent());
        MailTransport tr = transports.stream().filter(x -> x.name().equals(s.transport())).findFirst().orElse(null);
        if (s.enabled()) {
            if (tr == null) problems.add("mail.transport '" + s.transport() + "' is not a known transport");
            else problems.addAll(tr.configProblems(s));
            senders.forEach((k, v) -> { if (!v) problems.add("No sender identity for " + k + " (" + MailDocTypes.senderKey(k) + "): that kind is refused"); });
            for (String t : MailDocTypes.ALL) {
                String from = config.string(MailDocTypes.senderKey(t), null), rt = config.string(MailDocTypes.replyToKey(t), null);
                if (MailAddress.identity(from).filter(i -> MailAddress.placeholderDomain(i.address())).isPresent()) problems.add("The sender domain of " + t + " is still the placeholder (" + MailDocTypes.senderKey(t) + "): that kind is refused");
                if (rt == null || rt.isBlank()) { if (config.bool(MailConfigKeys.REQUIRE_REPLY_TO, null)) problems.add("No reply-to for " + t + " (" + MailDocTypes.replyToKey(t) + "): that kind is refused"); }
                else if (MailAddress.noReply(rt.trim()) || MailAddress.placeholderDomain(rt.trim())) problems.add("The reply-to of " + t + " is a no-reply or placeholder address (" + MailDocTypes.replyToKey(t) + "): that kind is refused");
            }
            if (s.internalDomains().isEmpty()) problems.add("mail.internal_domains is empty: alerts and hand-offs are refused");
        }
        out.put("senders", senders); out.put("problems", problems);
        return out;
    }
}
