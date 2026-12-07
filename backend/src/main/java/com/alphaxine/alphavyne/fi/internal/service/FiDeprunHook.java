package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class FiDeprunHook implements DocHook {
    private final AssetService assets;

    public FiDeprunHook(AssetService assets) { this.assets = assets; }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return FiDocTypes.DEPRUN; }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        if (Data.str(d.data(), "period") == null || !Data.str(d.data(), "period").matches("\\d{4}-(0[1-9]|1[0-2])")) throw new PlatformException.Invalid("Period must look like 2026-11.");
        return d;
    }

    @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return assets.runDepreciation(d, by); }
}
