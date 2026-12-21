package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.CANDIDATE;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.EMPDOC;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW2Config;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentGuard;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Who may see and add files on HR documents (HCM-016) and candidates (HCM-056, CVs). The files live in the documents module; HCM decides access, fail closed. */
public final class HcmAttachmentGuards {
    private HcmAttachmentGuards() {}

    @Component
    public static class EmployeeDocument implements AttachmentGuard {
        private final HcmCore core;
        private final ScopeService scope;

        public EmployeeDocument(HcmCore core, ScopeService scope) { this.core = core; this.scope = scope; }

        @Override public String refType() { return "hcm.empdoc"; }

        private Optional<Doc> doc(String id, Principal by) {
            if (!core.config().bool(HcmW2Config.ATTACHMENTS, null) || !by.has(HcmPermissions.MODULE_ACCESS)) return Optional.empty();
            return core.store().find(EMPDOC, id).filter(d -> scope.visible(by, d));
        }

        @Override public boolean canRead(String refId, Principal by) { return doc(refId, by).isPresent(); }

        /** HR with all-scope, or the person on their own document that is not marked confidential. */
        @Override public boolean canWrite(String refId, Principal by) {
            return doc(refId, by).filter(d -> core.isAll(by) || (!Data.bool(d.data(), "confidential") && scope.isSelf(by, Data.str(d.data(), "employee")))).isPresent();
        }
    }

    @Component
    public static class CandidateFile implements AttachmentGuard {
        private final HcmCore core;

        public CandidateFile(HcmCore core) { this.core = core; }

        @Override public String refType() { return "hcm.candidate"; }

        private boolean ok(String id, Principal by) {
            return core.config().bool(HcmW2Config.ATTACHMENTS, null) && (core.isAll(by) || by.has("hcm.candidate.update")) && core.store().find(CANDIDATE, id).isPresent();
        }

        @Override public boolean canRead(String refId, Principal by) { return ok(refId, by); }

        @Override public boolean canWrite(String refId, Principal by) { return ok(refId, by); }
    }
}
