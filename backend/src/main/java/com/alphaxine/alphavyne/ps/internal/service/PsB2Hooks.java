package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsB2;
import org.springframework.stereotype.Component;

public final class PsB2Hooks {
    private PsB2Hooks() {}

    /** Project versions (PS-010). */
    @Component
    public static class VersionHook implements DocHook {
        private final PsB2Service s;
        public VersionHook(PsB2Service s) { this.s = s; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsB2.VERSION; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return s.versionBeforeSave(d, creating); }
    }
}
