package com.alphaxine.alphavyne.platform.iam.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Persistence of the wave-1 account tools (iam V5): activity, sessions, composite roles, group mapping and access reviews. */
public interface AccessStore {
    record Activity(String userId, Instant lastLoginAt, Instant lastFailedAt, long loginCount) {}

    record Session(String id, String userId, Instant createdAt, Instant lastSeenAt, Instant expiresAt, Instant revokedAt, String revokedBy, String revokeReason) {
        public boolean open(Instant now) { return revokedAt == null && expiresAt.isAfter(now); }
    }

    record Campaign(long id, String name, String status, LocalDate dueDate, String createdBy, Instant createdAt, String closedBy, Instant closedAt) {}

    record Item(long id, long campaignId, String userId, String username, String reviewer, String snapshot, String decision, String decidedBy, Instant decidedAt, String comment) {}

    // ---- activity -------------------------------------------------------------------------------------------------------------
    void recordLogin(String userId, Instant at);

    void recordFailure(String userId, Instant at);

    Map<String, Activity> activity();

    // ---- sessions -------------------------------------------------------------------------------------------------------------
    void insertSession(Session s);

    Optional<Session> session(String id);

    void touchSession(String id, Instant at);

    /** Returns true if the session was open and is now revoked. */
    boolean revokeSession(String id, String by, Instant at, String reason);

    int revokeUserSessions(String userId, String by, Instant at, String reason);

    /** Newest first; with {@code openOnly} only sessions that are neither revoked nor expired at {@code now}. */
    List<Session> sessions(boolean openOnly, Instant now, int limit);

    int deleteSessionsEndedBefore(Instant cutoff);

    // ---- group mapping ----------------------------------------------------------------------------------------------------------
    /** group -> roles. */
    Map<String, Set<String>> groupRoles();

    void setGroupRoles(String group, Set<String> roles);

    // ---- access reviews ---------------------------------------------------------------------------------------------------------
    Campaign insertCampaign(Campaign c);

    Optional<Campaign> campaign(long id);

    List<Campaign> campaigns();

    void closeCampaign(long id, String by, Instant at);

    void insertItems(List<Item> items);

    List<Item> items(long campaignId);

    Optional<Item> item(long id);

    /** Decides a PENDING item; false if it was already decided. */
    /** Deletes closed campaigns (and their items) closed before the cutoff; returns how many campaigns. */
    int deleteCampaignsClosedBefore(Instant cutoff);

    int countSessionsEndedBefore(Instant cutoff);

    int countCampaignsClosedBefore(Instant cutoff);

    boolean decide(long itemId, String decision, String by, Instant at, String comment);
}
