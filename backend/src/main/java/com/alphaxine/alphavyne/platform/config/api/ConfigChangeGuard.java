package com.alphaxine.alphavyne.platform.config.api;

import java.util.List;

/**
 * A module's veto over a configuration change (wave A2, approval A-1301): a switch that must not be turned on before something else is true (for example, a signed accounting method) is
 * checked here, when the draft is saved and again when it is activated, so that the console refuses it with the reason. Return the problems, an empty list to allow the change.
 * Guards read the CURRENT active values through {@code current}; they never write.
 */
public interface ConfigChangeGuard {
    /** @param scope the scope of the change (a company code or "*"); @param value the new value; @param current read access to the active configuration. */
    List<String> check(String key, String scope, Object value, ConfigApi current);
}
