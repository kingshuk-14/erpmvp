package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.ArrayList;
import java.util.List;

/** Gap wave 3 Finance (worktree w60, large-design rows): the aggregate of its document types, reference kinds and permissions. Every switch ships off; no statutory value ships. */
public final class FiW3 {
    private FiW3() {}

    public static List<DocType> docTypes() {
        List<DocType> all = new ArrayList<>(FiW3Assets.docTypes());
        all.addAll(FiW3Ledgers.docTypes());
        all.addAll(FiW3Ar.docTypes());
        all.addAll(FiW3Group.docTypes());
        return all;
    }

    public static List<RefKind> refKinds() {
        List<RefKind> all = new ArrayList<>(FiW3Assets.refKinds());
        all.addAll(FiW3Ledgers.refKinds());
        all.addAll(FiW3Bank.refKinds());
        all.addAll(FiW3Statutory.refKinds());
        all.addAll(FiW3Currency.refKinds());
        all.addAll(FiW3Group.refKinds());
        all.addAll(FiW3Report.refKinds());
        return all;
    }

    public static List<PermissionDef> permissions() {
        List<PermissionDef> all = new ArrayList<>(FiW3Assets.permissions());
        all.addAll(FiW3Ledgers.permissions());
        all.addAll(FiW3Currency.permissions());
        all.addAll(FiW3Bank.permissions());
        all.addAll(FiW3Statutory.permissions());
        all.addAll(FiW3Group.permissions());
        all.addAll(FiW3Report.permissions());
        return all;
    }
}
