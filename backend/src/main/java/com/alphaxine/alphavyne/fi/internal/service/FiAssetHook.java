package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class FiAssetHook implements DocHook {
    private final AssetService assets;

    public FiAssetHook(AssetService assets) { this.assets = assets; }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return FiDocTypes.ASSET; }

    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return assets.beforeSaveAsset(d); }

    @Override public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) { return assets.onAssetTransition(d, action, params, by); }
}
