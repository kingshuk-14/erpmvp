package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.iam.internal.AccessStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** Test double of the wave-1 account tools store. */
public class InMemoryAccessStore implements AccessStore {
    private final Map<String, Activity> activity = new LinkedHashMap<>();
    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private final Map<String, Set<String>> groups = new TreeMap<>();
    private final Map<Long, Campaign> campaigns = new LinkedHashMap<>();
    private final Map<Long, Item> items = new LinkedHashMap<>();
    private long seq = 0, itemSeq = 0;

    @Override public synchronized void recordLogin(String userId, Instant at) {
        Activity a = activity.get(userId);
        activity.put(userId, new Activity(userId, at, a == null ? null : a.lastFailedAt(), (a == null ? 0 : a.loginCount()) + 1));
    }

    @Override public synchronized void recordFailure(String userId, Instant at) {
        Activity a = activity.get(userId);
        activity.put(userId, new Activity(userId, a == null ? null : a.lastLoginAt(), at, a == null ? 0 : a.loginCount()));
    }

    @Override public synchronized Map<String, Activity> activity() { return new LinkedHashMap<>(activity); }

    @Override public synchronized void insertSession(Session s) { sessions.put(s.id(), s); }

    @Override public synchronized Optional<Session> session(String id) { return Optional.ofNullable(sessions.get(id)); }

    @Override public synchronized void touchSession(String id, Instant at) {
        Session s = sessions.get(id);
        if (s != null && s.revokedAt() == null) sessions.put(id, new Session(id, s.userId(), s.createdAt(), at, s.expiresAt(), null, null, null));
    }

    @Override public synchronized boolean revokeSession(String id, String by, Instant at, String reason) {
        Session s = sessions.get(id);
        if (s == null || s.revokedAt() != null) return false;
        sessions.put(id, new Session(id, s.userId(), s.createdAt(), s.lastSeenAt(), s.expiresAt(), at, by, reason));
        return true;
    }

    @Override public synchronized int revokeUserSessions(String userId, String by, Instant at, String reason) {
        int n = 0;
        for (Session s : new ArrayList<>(sessions.values())) if (s.userId().equals(userId) && s.revokedAt() == null && s.expiresAt().isAfter(at)) { revokeSession(s.id(), by, at, reason); n++; }
        return n;
    }

    @Override public synchronized List<Session> sessions(boolean openOnly, Instant now, int limit) {
        List<Session> out = new ArrayList<>();
        for (Session s : sessions.values()) if (!openOnly || s.open(now)) out.add(s);
        out.sort(Comparator.comparing(Session::createdAt).reversed());
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    @Override public synchronized int deleteSessionsEndedBefore(Instant cutoff) {
        int before = sessions.size();
        sessions.values().removeIf(s -> (s.revokedAt() != null && s.revokedAt().isBefore(cutoff)) || s.expiresAt().isBefore(cutoff));
        return before - sessions.size();
    }

    @Override public synchronized int deleteCampaignsClosedBefore(Instant cutoff) {
        List<Long> ids = new ArrayList<>();
        for (Campaign c : campaigns.values()) if ("CLOSED".equals(c.status()) && c.closedAt() != null && c.closedAt().isBefore(cutoff)) ids.add(c.id());
        for (Long id : ids) { campaigns.remove(id); items.values().removeIf(i -> i.campaignId() == id); }
        return ids.size();
    }

    @Override public synchronized int countSessionsEndedBefore(Instant cutoff) {
        int n = 0;
        for (Session s : sessions.values()) if ((s.revokedAt() != null && s.revokedAt().isBefore(cutoff)) || s.expiresAt().isBefore(cutoff)) n++;
        return n;
    }

    @Override public synchronized int countCampaignsClosedBefore(Instant cutoff) {
        int n = 0;
        for (Campaign c : campaigns.values()) if ("CLOSED".equals(c.status()) && c.closedAt() != null && c.closedAt().isBefore(cutoff)) n++;
        return n;
    }

    @Override public synchronized Map<String, Set<String>> groupRoles() { Map<String, Set<String>> m = new TreeMap<>(); groups.forEach((k, v) -> m.put(k, new LinkedHashSet<>(v))); return m; }

    @Override public synchronized void setGroupRoles(String group, Set<String> roles) { if (roles.isEmpty()) groups.remove(group); else groups.put(group, new LinkedHashSet<>(roles)); }

    @Override public synchronized Campaign insertCampaign(Campaign c) {
        Campaign n = new Campaign(++seq, c.name(), c.status(), c.dueDate(), c.createdBy(), c.createdAt(), null, null);
        campaigns.put(n.id(), n);
        return n;
    }

    @Override public synchronized Optional<Campaign> campaign(long id) { return Optional.ofNullable(campaigns.get(id)); }

    @Override public synchronized List<Campaign> campaigns() { List<Campaign> l = new ArrayList<>(campaigns.values()); l.sort(Comparator.comparingLong(Campaign::id).reversed()); return l; }

    @Override public synchronized void closeCampaign(long id, String by, Instant at) {
        Campaign c = campaigns.get(id);
        if (c != null && "OPEN".equals(c.status())) campaigns.put(id, new Campaign(id, c.name(), "CLOSED", c.dueDate(), c.createdBy(), c.createdAt(), by, at));
    }

    @Override public synchronized void insertItems(List<Item> in) {
        for (Item i : in) { long id = ++itemSeq; items.put(id, new Item(id, i.campaignId(), i.userId(), i.username(), i.reviewer(), i.snapshot(), "PENDING", null, null, null)); }
    }

    @Override public synchronized List<Item> items(long campaignId) {
        List<Item> l = new ArrayList<>();
        for (Item i : items.values()) if (i.campaignId() == campaignId) l.add(i);
        l.sort(Comparator.comparing(Item::username));
        return l;
    }

    @Override public synchronized Optional<Item> item(long id) { return Optional.ofNullable(items.get(id)); }

    @Override public synchronized boolean decide(long itemId, String decision, String by, Instant at, String comment) {
        Item i = items.get(itemId);
        if (i == null || !"PENDING".equals(i.decision())) return false;
        items.put(itemId, new Item(i.id(), i.campaignId(), i.userId(), i.username(), i.reviewer(), i.snapshot(), decision, by, at, comment));
        return true;
    }
}
