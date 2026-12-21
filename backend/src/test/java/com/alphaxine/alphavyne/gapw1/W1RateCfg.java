package com.alphaxine.alphavyne.gapw1;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.List;
import java.util.Optional;

/** Config double for the shared limiter: only the switch. */
public final class W1RateCfg implements ConfigApi {
    public boolean on;
    @Override public Optional<Object> value(String key, String scope) { return Optional.of(on); }
    @Override public String string(String key, String scope) { return String.valueOf(on); }
    @Override public long number(String key, String scope) { return 0; }
    @Override public boolean bool(String key, String scope) { return on; }
    @Override public List<String> stringList(String key, String scope) { return List.of(); }
}
