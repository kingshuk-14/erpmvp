package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.wm.api.WmDocTypes;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class WmHooks {
    private WmHooks() {}

    @Component
    public static class BinHook implements DocHook {
        private final WarehouseService s;
        public BinHook(WarehouseService s) { this.s = s; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return WmDocTypes.BIN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSaveBin(d); }
    }

    @Component
    public static class TaskHook implements DocHook {
        private final WarehouseService s;
        public TaskHook(WarehouseService s) { this.s = s; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return WmDocTypes.TASK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSaveTask(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTaskTransition(d, a, p, by); }
    }

    @Component
    public static class SessionHook implements DocHook {
        private final ScanCore s;
        public SessionHook(ScanCore s) { this.s = s; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return WmDocTypes.SCANSESSION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSaveSession(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onSessionTransition(d, a, by); }
    }

    @Component
    public static class WaveHook implements DocHook {
        private final WaveService s;
        public WaveHook(WaveService s) { this.s = s; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return WmDocTypes.WAVE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, by); }
    }

    @Component
    public static class XDockHook implements DocHook {
        private final CrossDockService s;
        public XDockHook(CrossDockService s) { this.s = s; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return WmDocTypes.XDOCK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSave(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return s.onTransition(d, a, by); }
    }
}
