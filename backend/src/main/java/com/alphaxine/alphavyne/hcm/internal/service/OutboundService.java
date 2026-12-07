package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.OUTBOUND;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** OUTBOUND documents are written by the system when a process hands something to an external service (HcmCore.dispatch); people can only hand a failed or untransmitted request over again. */
@Service
public class OutboundService implements KindService {
    private final HcmCore core;

    public OutboundService(HcmCore core) { this.core = core; }

    @Override public Set<String> kinds() { return Set.of(OUTBOUND); }

    @Override public Doc save(Doc d, Principal by, boolean creating) { throw new PlatformException.Invalid("Outbound requests are created by the system when a process hands something to an external service."); }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) { return core.attempt(d); }
}
