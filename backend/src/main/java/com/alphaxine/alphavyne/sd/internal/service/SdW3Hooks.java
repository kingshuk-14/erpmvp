package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdW3;
import java.util.Map;
import org.springframework.stereotype.Component;

/** DocEngine hooks of the wave W3 Sales documents. */
public final class SdW3Hooks {
    private SdW3Hooks() {}

    @Component
    public static class PackingHook implements DocHook {
        private final SdW3Service w3;
        public PackingHook(SdW3Service w3) { this.w3 = w3; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW3.PACKING; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.packingSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "reopen".equals(action) || "close".equals(action) ? w3.packingSave(d) : d; }
    }

    @Component
    public static class SchedAgrHook implements DocHook {
        private final SdW3Service w3;
        public SchedAgrHook(SdW3Service w3) { this.w3 = w3; }
        @Override public String module() { return "sd"; }
        @Override public String kind() { return SdW3.SCHED_AGR; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return w3.schedAgrSave(d); }
        @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) { return "release".equals(action) ? w3.schedAgrRelease(d, p, by) : d; }
    }
}
