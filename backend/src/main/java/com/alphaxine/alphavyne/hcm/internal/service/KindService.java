package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import java.util.Set;

/** Business rules of a group of HCM document kinds; the {@link HcmHooks.Router} sends each document to the service that owns its kind. */
public interface KindService {
    Set<String> kinds();

    Doc save(Doc d, Principal by, boolean creating);

    Doc act(Doc d, String action, Map<String, Object> params, Principal by);
}
