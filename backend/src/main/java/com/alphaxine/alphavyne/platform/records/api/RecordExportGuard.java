package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Optional;

/**
 * A module that applies extra visibility rules of its own (HCM: only your team, redacted fields) says so here, so that the generic list export (PLATFORM-059) never hands out
 * more than the module's own screens do. Return the reason to refuse the export of that document kind, or empty to allow it. All guards are asked; any refusal wins.
 */
public interface RecordExportGuard {
    Optional<String> refuse(String module, String kind, Principal by);
}
