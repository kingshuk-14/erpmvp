package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the wave W3 Materials documents. */
public final class MmW3Hooks {
    private MmW3Hooks() {}

    @Component
    public static class OutlineHook implements DocHook {
        private final MmW3Service w3;
        public OutlineHook(MmW3Service w3) { this.w3 = w3; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW3.OUTLINE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.outlineSave(d); }
    }

    @Component
    public static class CatMoveHook implements DocHook {
        private final MmW3Service w3;
        public CatMoveHook(MmW3Service w3) { this.w3 = w3; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW3.CAT_MOVE; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.catMoveSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "post".equals(action) ? w3.catMovePost(d, by) : "reverse".equals(action) ? w3.catMoveReverse(d, p, by) : d; }
    }

    @Component
    public static class RevalHook implements DocHook {
        private final MmW3Service w3;
        public RevalHook(MmW3Service w3) { this.w3 = w3; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW3.REVALUATION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.revalSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "post".equals(action) ? w3.revalPost(d, by) : d; }
    }

    @Component
    public static class LandedHook implements DocHook {
        private final MmW3Service w3;
        public LandedHook(MmW3Service w3) { this.w3 = w3; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW3.LANDED_COST; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.landedSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "post".equals(action) ? w3.landedPost(d, by) : d; }
    }

    @Component
    public static class GrirLoadHook implements DocHook {
        private final MmW3Service w3;
        public GrirLoadHook(MmW3Service w3) { this.w3 = w3; }
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmW3.GRIR_LOAD; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.grirLoadSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "post".equals(action) ? w3.grirLoadPost(d, by) : d; }
    }
}
