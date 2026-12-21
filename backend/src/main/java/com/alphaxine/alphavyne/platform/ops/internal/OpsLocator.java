package com.alphaxine.alphavyne.platform.ops.internal;

import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.common.privacy.PersonalDataLocator;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Application log lines and recorded refusals name the person who triggered them: found by login, erasable. */
@Component
public class OpsLocator implements PersonalDataLocator {
    private final RecordStores stores;
    public OpsLocator(RecordStores stores) { this.stores = stores; }
    @Override public String code() { return "OPS"; }

    @Override public List<Hit> find(String subject) {
        List<Hit> out = new ArrayList<>();
        for (String kind : new String[] {AppLogService.APPLOG, AppLogService.DENIAL}) {
            long n = stores.of(AppLogService.MODULE).list(RecordStore.Query.of(kind).data("user", subject).limit(5000)).size();
            if (n > 0) out.add(new Hit(code(), "ops." + kind, kind.equals(AppLogService.APPLOG) ? "Application log lines raised by this person's requests" : "Recorded refusals of this person", n, true));
        }
        return out;
    }

    @Override public long erase(String subject) {
        long n = 0;
        for (String kind : new String[] {AppLogService.APPLOG, AppLogService.DENIAL}) n += stores.of(AppLogService.MODULE).deleteByData(kind, "user", subject);
        return n;
    }
}
