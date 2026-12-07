package com.alphaxine.alphavyne.platform.ai.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Persistence for provider settings, per-use-case routes, AI settings (redaction rules) and the usage log. */
public interface AiStore {
    record Provider(String id, String kind, boolean enabled, String endpoint, String model, String credentialRef,
                    Set<String> dataClasses, String region, String project, String apiVersion,
                    int timeoutSeconds, int maxRetries, int callsPerMinute, long tokensPerDay) {}

    record Usage(Instant at, String providerId, String useCase, String username, String status, long tokensIn, long tokensOut,
                 long millis, int redactions, String detail) {}

    List<Provider> providers();

    Optional<Provider> provider(String id);

    void saveProvider(Provider p);

    Map<String, String> routes();

    /** providerId null removes the route. */
    void setRoute(String useCase, String providerId);

    Optional<String> setting(String key);

    void setSetting(String key, String value);

    void log(Usage u);

    /** Newest first. */
    List<Usage> usage(int limit);

    long tokensSince(String providerId, Instant since);

    long callsSince(String providerId, Instant since);
}
