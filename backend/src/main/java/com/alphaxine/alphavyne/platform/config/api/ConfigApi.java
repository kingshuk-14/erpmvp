package com.alphaxine.alphavyne.platform.config.api;

import java.util.List;
import java.util.Optional;

/**
 * Read access to ACTIVE configuration. Lookup order: the given scope, then "*"; if neither exists, the key's
 * declared default. Drafts are never visible here.
 */
public interface ConfigApi {
    Optional<Object> value(String key, String scope);

    String string(String key, String scope);

    long number(String key, String scope);

    boolean bool(String key, String scope);

    List<String> stringList(String key, String scope);
}
