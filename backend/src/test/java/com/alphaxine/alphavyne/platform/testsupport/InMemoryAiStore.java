package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.ai.internal.AiStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

public class InMemoryAiStore implements AiStore {
    private final Map<String, Provider> providers = new TreeMap<>();
    private final Map<String, String> routes = new LinkedHashMap<>();
    private final Map<String, String> settings = new LinkedHashMap<>();
    public final List<Usage> log = new ArrayList<>();

    @Override public synchronized List<Provider> providers() { return new ArrayList<>(providers.values()); }
    @Override public synchronized Optional<Provider> provider(String id) { return Optional.ofNullable(providers.get(id)); }
    @Override public synchronized void saveProvider(Provider p) { providers.put(p.id(), p); }
    @Override public synchronized Map<String, String> routes() { return new LinkedHashMap<>(routes); }
    @Override public synchronized void setRoute(String u, String p) { if (p == null) routes.remove(u); else routes.put(u, p); }
    @Override public synchronized Optional<String> setting(String k) { return Optional.ofNullable(settings.get(k)); }
    @Override public synchronized void setSetting(String k, String v) { settings.put(k, v); }
    @Override public synchronized void log(Usage u) { log.add(u); }
    @Override public synchronized List<Usage> usage(int limit) { List<Usage> r = new ArrayList<>(log); java.util.Collections.reverse(r); return r.subList(0, Math.min(limit, r.size())); }
    @Override public synchronized long tokensSince(String id, Instant since) { return log.stream().filter(u -> u.providerId().equals(id) && !u.at().isBefore(since) && u.status().equals("OK")).mapToLong(u -> u.tokensIn() + u.tokensOut()).sum(); }
    @Override public synchronized long callsSince(String id, Instant since) { return log.stream().filter(u -> u.providerId().equals(id) && !u.at().isBefore(since) && (u.status().equals("OK") || u.status().equals("ERROR"))).count(); }
}
