package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the wave W2 Materials documents. */
public final class MmW2Hooks {
    private MmW2Hooks() {}

    @Component
    public static class CountHook implements DocHook {
        private final MmW2Service w2;
        public CountHook(MmW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW2.PHYSCOUNT; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return w2.onTransition(d, action, p, by); }
    }

    @Component
    public static class BatchHook implements DocHook {
        private final MmW2Service w2;
        public BatchHook(MmW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW2.BATCH_MASTER; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.batchSave(d, creating); }
    }

    @Component
    public static class ScheduleHook implements DocHook {
        private final MmW2Service w2;
        public ScheduleHook(MmW2Service w2) { this.w2 = w2; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW2.PO_SCHEDULE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w2.scheduleSave(d); }
    }
}
