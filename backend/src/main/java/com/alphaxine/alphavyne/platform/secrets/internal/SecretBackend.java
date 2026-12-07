package com.alphaxine.alphavyne.platform.secrets.internal;

import java.io.IOException;
import java.util.Optional;

/** One reference scheme. {@code fetch} gets the text after "scheme:"; return empty if the secret does not exist. */
public interface SecretBackend {
    String scheme();

    Optional<String> fetch(String locator) throws IOException;
}
