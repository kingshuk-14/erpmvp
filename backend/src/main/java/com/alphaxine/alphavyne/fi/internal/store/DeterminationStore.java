package com.alphaxine.alphavyne.fi.internal.store;

import com.alphaxine.alphavyne.fi.internal.domain.DeterminationRule;
import com.alphaxine.alphavyne.fi.internal.domain.PostingEvent;
import com.alphaxine.alphavyne.fi.internal.domain.PostingRef;
import java.util.List;
import java.util.Optional;

/** Persistence port for posting events, determination rules and the source-document register. */
public interface DeterminationStore {
    List<PostingEvent> events();

    Optional<PostingEvent> event(String code);

    /** All rules (including inactive), or only those of one event when {@code eventCode} is non-null. Ordered by event, key, id. */
    List<DeterminationRule> rules(String eventCode);

    Optional<DeterminationRule> rule(long id);

    /** Returns the new id. */
    long insertRule(DeterminationRule rule);

    void updateRule(long id, String accountCode, String description, boolean active);

    /** False when a rule with the same key (event, account key, dimensions) already exists. */
    boolean ruleKeyExists(DeterminationRule rule);

    /** False if this source document was already posted for this event (the insert-only register is the idempotency guard). */
    boolean insertPostingRef(PostingRef ref);

    Optional<PostingRef> postingRef(String company, String sourceModule, String sourceType, String sourceId, String event);

    /** The posting that produced an FI document, if it came through PostingApi. */
    Optional<PostingRef> postingRefOfEntry(String company, String entryNumber);
}
