package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Candidate nurturing messages (HCM-006): one message to a talent pool, approved by a second person, then handed to the e-mail channel for every pool candidate who agreed to
 * career news and has not opted out. Each hand-off is an OUTBOUND document; the shipped adapter transmits nothing (A-22, A-601). Consent wording and retention are not built (A-601).
 */
@Service
public class NurtureService implements KindService {
    private final HcmCore core;

    public NurtureService(HcmCore core) { this.core = core; }

    @Override public Set<String> kinds() { return Set.of(NURTURE); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        if (core.ref(R_TALENT_POOL, Data.str(d.data(), "pool")).isEmpty()) throw new PlatformException.Invalid("Talent pool " + Data.str(d.data(), "pool") + " does not exist.");
        return creating ? d.put("author", by.username()) : d;
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "approve":
                if (by.username().equals(Data.str(d.data(), "author"))) throw new PlatformException.Forbidden("A message must be approved by someone other than its author.");
                return d.put("approvedBy", by.username());
            case "send": {
                long queued = 0, handed = 0, noConsent = 0, optOut = 0;
                String pool = Data.str(d.data(), "pool");
                for (Doc c : core.byField(CANDIDATE, "pool", pool)) {
                    if (!Set.of("POOL", "ACTIVE").contains(c.status())) continue;
                    if (Data.bool(c.data(), "nurtureOptOut")) { optOut++; continue; }
                    if (!Data.bool(c.data(), "nurtureConsent")) { noConsent++; continue; }
                    Doc out = core.dispatch("EMAIL", Data.str(d.data(), "subject"), Data.str(d.data(), "body").replace("{name}", String.valueOf(Data.str(c.data(), "name"))), Data.str(c.data(), "email"), CANDIDATE, c.number(), by.username());
                    queued++;
                    if ("SENT".equals(Data.str(out.data(), "delivery"))) handed++;
                }
                core.audit(by.username(), "NURTURE_SENT", NURTURE, d.number(), queued + " handed to the e-mail channel, " + noConsent + " without consent, " + optOut + " opted out");
                return d.put("recipients", queued).put("transmitted", handed).put("notTransmitted", queued - handed).put("skippedNoConsent", noConsent).put("skippedOptOut", optOut).put("sentOn", core.today().toString());
            }
            default: return d;
        }
    }
}
