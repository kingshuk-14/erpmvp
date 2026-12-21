package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.mail.internal.MailStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

public class InMemoryMailStore implements MailStore {
    private final TreeMap<Long, Row> rows = new TreeMap<>();
    private long next = 1;

    @Override public synchronized long insert(Row r) { long id = next++; rows.put(id, r.withId(id)); return id; }

    @Override public synchronized void update(Row r) { rows.put(r.id(), r); }

    @Override
    public synchronized boolean claimRetry(long id, int expectedAttempts, Instant at) {
        Row r = rows.get(id);
        if (r == null || r.attempts() != expectedAttempts || SENT.equals(r.status())) return false;
        rows.put(id, new Row(r.id(), r.docType(), r.to(), r.subject(), r.status(), r.reason(), r.retryable(), r.provider(), r.providerMessageId(), r.sender(), r.replyTo(), r.origin(), r.relatedKind(), r.relatedNumber(),
                r.idempotencyKey(), r.requestedBy(), r.createdAt(), at, r.attempts() + 1, r.body(), r.attachmentName(), r.attachmentType(), r.attachment(), r.bodyPurgedAt()));
        return true;
    }

    @Override public synchronized Optional<Row> find(long id) { return Optional.ofNullable(rows.get(id)); }

    @Override
    public synchronized List<Row> list(String status, String docType, int limit) {
        List<Row> out = new ArrayList<>();
        for (Row r : rows.descendingMap().values()) {
            if (status != null && !status.isBlank() && !status.equals(r.status())) continue;
            if (docType != null && !docType.isBlank() && !docType.equals(r.docType())) continue;
            out.add(r);
            if (out.size() >= limit) break;
        }
        return out;
    }

    @Override public synchronized Optional<Row> sentByKey(String key) { return key == null || key.isBlank() ? Optional.empty() : rows.values().stream().filter(r -> SENT.equals(r.status()) && key.equals(r.idempotencyKey())).min(Comparator.comparingLong(Row::id)); }

    @Override public synchronized long sentBetween(Instant from, Instant to) { return rows.values().stream().filter(r -> SENT.equals(r.status()) && !r.lastAttemptAt().isBefore(from) && r.lastAttemptAt().isBefore(to)).count(); }

    @Override
    public synchronized int purgeBodies(Instant before, Instant now) {
        int n = 0;
        for (var e : new ArrayList<>(rows.entrySet())) {
            Row r = e.getValue();
            if (r.createdAt().isBefore(before) && (r.body() != null || r.attachment() != null)) {
                rows.put(e.getKey(), new Row(r.id(), r.docType(), r.to(), r.subject(), r.status(), r.reason(), r.retryable(), r.provider(), r.providerMessageId(), r.sender(), r.replyTo(), r.origin(), r.relatedKind(), r.relatedNumber(),
                        r.idempotencyKey(), r.requestedBy(), r.createdAt(), r.lastAttemptAt(), r.attempts(), null, r.attachmentName(), r.attachmentType(), null, now));
                n++;
            }
        }
        return n;
    }
}
