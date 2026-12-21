package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.privacy.RetentionTarget;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** What the retention run may purge in iam: ended sessions and closed access-review campaigns. Never users, roles or the audit trail. */
public final class IamRetention {
    private IamRetention() {}

    @Component public static class Sessions implements RetentionTarget {
        private final AccessStore store;
        public Sessions(AccessStore store) { this.store = store; }
        @Override public String code() { return "IAM_SESSION"; }
        @Override public String description() { return "Ended or expired server-side sessions"; }
        @Override public String configKey() { return IamConfigKeys.SESSION_DAYS; }
        @Override public long eligible(Instant cutoff) { return store.countSessionsEndedBefore(cutoff); }
        @Override public long purge(Instant cutoff) { return store.deleteSessionsEndedBefore(cutoff); }
    }

    @Component public static class Campaigns implements RetentionTarget {
        private final AccessStore store;
        public Campaigns(AccessStore store) { this.store = store; }
        @Override public String code() { return "IAM_RECERT"; }
        @Override public String description() { return "Closed access-review campaigns with their decisions"; }
        @Override public String configKey() { return IamConfigKeys.RECERT_DAYS; }
        @Override public long eligible(Instant cutoff) { return store.countCampaignsClosedBefore(cutoff); }
        @Override public long purge(Instant cutoff) { return store.deleteCampaignsClosedBefore(cutoff); }
    }
}
