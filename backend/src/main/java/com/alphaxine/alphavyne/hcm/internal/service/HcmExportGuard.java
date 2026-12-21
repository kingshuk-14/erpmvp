package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.platform.records.api.RecordExportGuard;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** HCM lists are limited to the people the caller may see and have fields redacted by the people-visibility rules, which the generic export does not know: HR data is exported only through the employee report (HCM-097). */
@Component
public class HcmExportGuard implements RecordExportGuard {
    @Override public Optional<String> refuse(String module, String kind, Principal by) {
        return "hcm".equals(module) ? Optional.of("HR lists cannot be exported from the list page; use Human Capital > Employee report, which applies the people-visibility rules.") : Optional.empty();
    }
}
