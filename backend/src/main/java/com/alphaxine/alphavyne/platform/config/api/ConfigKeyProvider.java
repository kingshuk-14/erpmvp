package com.alphaxine.alphavyne.platform.config.api;

import java.util.List;

/** Each module registers the keys it owns by exposing one bean of this type. */
public interface ConfigKeyProvider {
    List<ConfigKeySpec> keys();
}
