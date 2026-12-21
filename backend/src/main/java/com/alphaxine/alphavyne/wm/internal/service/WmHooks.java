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
        private WmW4Service w4;
        public BinHook(WarehouseService s) { this.s = s; }
        @org.springframework.beans.factory.annotation.Autowired(required = false) public void setW4(WmW4Service w4) { this.w4 = w4; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return WmDocTypes.BIN; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSaveBin(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return w4 == null ? d : w4.binAct(d, a, p, by); }
        @Override public boolean visible(Doc d, Principal by) { return w4 == null || w4.visible(d, by); }
    }

    @Component
    public static class TaskHook implements DocHook {
        private final WarehouseService s;
        private WmW4Service w4;
        private WmW4Flows flows;
        public TaskHook(WarehouseService s) { this.s = s; }
        @org.springframework.beans.factory.annotation.Autowired(required = false) public void setW4(WmW4Service w4) { this.w4 = w4; }
        @org.springframework.beans.factory.annotation.Autowired(required = false) public void setFlows(WmW4Flows flows) { this.flows = flows; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return WmDocTypes.TASK; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.beforeSaveTask(d); }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if ("confirm_short".equals(a)) {
                if (flows == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Pick differences are switched off.");
                return flows.confirmShort(d, p, by);
            }
            return s.onTaskTransition(d, a, p, by);
        }
        @Override public boolean visible(Doc d, Principal by) { return w4 == null || w4.visible(d, by); }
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

    @Component
    public static class TransferReqHook implements DocHook {
        private WmW4Service w4;
        private WmW4Flows flows;
        @org.springframework.beans.factory.annotation.Autowired(required = false) public void setW4(WmW4Service w4) { this.w4 = w4; }
        @org.springframework.beans.factory.annotation.Autowired(required = false) public void setFlows(WmW4Flows flows) { this.flows = flows; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.wm.api.WmW4.TRANSFER_REQ; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (w4 == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Transfer requirements are switched off.");
            return w4.requirementSave(d);
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) {
            if (flows == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Transfer requirements are switched off.");
            return flows.requirementAct(d, a, p, by);
        }
    }

    @Component
    public static class LoadingHook implements DocHook {
        private WmW4Service w4;
        @org.springframework.beans.factory.annotation.Autowired(required = false) public void setW4(WmW4Service w4) { this.w4 = w4; }
        @Override public String module() { return "wm"; }
        @Override public String kind() { return com.alphaxine.alphavyne.wm.api.WmW4.LOADING; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (w4 == null) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Loading is switched off.");
            return w4.loadingSave(d);
        }
        @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return w4 == null ? d : w4.loadingAct(d, a, p, by); }
    }
}
