package com.alphaxine.alphavyne.platform.notify.internal;

import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.notify.api.NotifyTypes;
import com.alphaxine.alphavyne.platform.common.privacy.KindRetention;
import com.alphaxine.alphavyne.platform.common.privacy.PersonalDataLocator;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import java.util.List;
import org.springframework.stereotype.Component;

/** Read in-app notifications are purged after privacy.retention.notification_days; unread ones stay. A person's notifications are found (and erasable) by login. */
public final class NotifyRetention {
    private NotifyRetention() {}

    @Component public static class ReadNotifications extends KindRetention {
        public ReadNotifications(RecordStores s) { super(s, NotifyTypes.MODULE, NotifyService.NOTIFICATION, NotifyService.READ); }
        @Override public String code() { return "NOTIFY_READ"; }
        @Override public String description() { return "Read in-app notifications"; }
        @Override public String configKey() { return PrivacyRetention.NOTIFICATION_DAYS; }
    }

    @Component public static class Locator implements PersonalDataLocator {
        private final RecordStores stores;
        public Locator(RecordStores stores) { this.stores = stores; }
        @Override public String code() { return "NOTIFY"; }

        @Override public List<Hit> find(String subject) {
            long n = stores.of(NotifyTypes.MODULE).list(RecordStore.Query.of(NotifyService.NOTIFICATION).data("user", subject).limit(5000)).size();
            return n == 0 ? List.of() : List.of(new Hit(code(), "notify.NOTIFICATION", "In-app notifications addressed to this person (the text can name third persons)", n, true));
        }

        @Override public long erase(String subject) { return stores.of(NotifyTypes.MODULE).deleteByData(NotifyService.NOTIFICATION, "user", subject); }
    }
}
