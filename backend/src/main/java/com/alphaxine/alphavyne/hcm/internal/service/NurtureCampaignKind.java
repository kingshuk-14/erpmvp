package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmW3Types;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW3Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Rules of the nurturing campaign document (HCM-062): switch, pool, at least one step, approval by a second person. Sending is HcmW3Service.runCampaigns. */
@Service
public class NurtureCampaignKind implements KindService {
    private final HcmCore core;

    public NurtureCampaignKind(HcmCore core) { this.core = core; }

    private void require() { if (!core.config().bool(HcmW3Config.NURTURE_CAMPAIGNS, null)) throw new PlatformException.Conflict("Nurturing campaigns are switched off (" + HcmW3Config.NURTURE_CAMPAIGNS + ")."); }

    @Override public Set<String> kinds() { return Set.of(HcmW3Types.NURTURECAMP); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        require();
        if (core.ref(com.alphaxine.alphavyne.hcm.api.HcmDocTypes.R_TALENT_POOL, Data.str(d.data(), "pool")).isEmpty()) throw new PlatformException.Invalid("Talent pool " + Data.str(d.data(), "pool") + " does not exist.");
        if (Data.lines(d.data()).isEmpty()) throw new PlatformException.Invalid("A campaign needs at least one step.");
        return creating ? d.put("author", by.username()) : d;
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        require();
        if ("approve".equals(action)) {
            if (by.username().equals(Data.str(d.data(), "author"))) throw new PlatformException.Forbidden("A campaign must be approved by someone other than its author.");
            return d.put("approvedBy", by.username());
        }
        return d;
    }
}
