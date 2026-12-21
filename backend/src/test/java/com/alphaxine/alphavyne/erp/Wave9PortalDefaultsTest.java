package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.sd.internal.config.SdExtConfigKeys;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-821 and A-822: the customer portal ships OFF, with an EMPTY allow-list, the limits as agreed and no trusted proxy; no new limit keys were added. */
class Wave9PortalDefaultsTest {
    @Test void portalShipsOffWithAnEmptyAllowListAndTheAgreedEdgeValues() {
        Map<String, Object> d = new HashMap<>();
        for (ConfigKeySpec k : new SdExtConfigKeys().keys()) d.put(k.key(), k.defaultValue());
        assertEquals(false, d.get("sd.portal.enabled"));
        assertEquals(List.of(), d.get("sd.portal.allowed_customers"), "no customer, no placeholder or test account");
        assertEquals(false, d.get("sd.portal.trust_proxy"), "X-Forwarded-For is trusted only where the WAF sets it");
        assertEquals(120L, d.get("sd.portal.rate_ip_per_min"));
        assertEquals(60L, d.get("sd.portal.rate_account_per_min"));
        assertTrue(d.keySet().stream().filter(k -> k.startsWith("sd.portal.")).count() <= 10, "no new limit keys: " + d.keySet());
    }
}
