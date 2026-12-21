package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;

/** Fail-closed switches of the gap-wave features: a kind whose switch is off cannot be created, changed or acted on. */
final class B1Gate {
    private B1Gate() {}

    static void require(HcmCore core, String kind) {
        String key = HcmB1Config.KIND_SWITCH.get(kind);
        if (key != null && !core.config().bool(key, null)) throw new PlatformException.Conflict("This feature is switched off (" + key + "). An administrator turns it on in the configuration.");
    }

    static void requireKey(HcmCore core, String key, String what) {
        if (!core.config().bool(key, null)) throw new PlatformException.Conflict(what + " is switched off (" + key + ").");
    }

    static boolean on(HcmCore core, String key) { return core.config().bool(key, null); }
}
