package com.alphaxine.alphavyne.fi;

import com.alphaxine.alphavyne.fi.internal.domain.DeterminationRule;
import com.alphaxine.alphavyne.fi.internal.domain.PostingEvent;
import com.alphaxine.alphavyne.fi.internal.domain.PostingRef;
import com.alphaxine.alphavyne.fi.internal.store.DeterminationStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Test double. The seeded posting events are read from the V2 migration itself, so the unit tests and the real database cannot
 * drift apart on what the event templates are.
 */
public class InMemoryDeterminationStore implements DeterminationStore {
    private final Map<String, String> eventDescriptions = new LinkedHashMap<>();
    private final Map<String, List<PostingEvent.EventLine>> eventLines = new LinkedHashMap<>();
    private final Map<Long, DeterminationRule> rules = new LinkedHashMap<>();
    private final Map<String, PostingRef> refs = new LinkedHashMap<>();
    private long seq = 0;

    public InMemoryDeterminationStore() {
        try {
            StringBuilder all = new StringBuilder();
            try (var files = Files.list(Path.of("src/main/resources/db/migration/fi"))) {
                for (Path f : (Iterable<Path>) files.filter(x -> x.getFileName().toString().matches("V([2-9]|[1-9][0-9])__.*\\.sql")).sorted()::iterator) all.append(Files.readString(f)).append('\n');
            }
            String sql = all.toString();
            Matcher ev = Pattern.compile("^ \\('([A-Z_]+)',\\s*'([^']*)'\\)[,;]\\s*$", Pattern.MULTILINE).matcher(sql);
            while (ev.find()) eventDescriptions.put(ev.group(1), ev.group(2));
            Matcher ln = Pattern.compile("\\('([A-Z_]+)',(\\d+),'([DC])','([A-Z_]+)','([A-Z_]+)',(NULL|'AP'|'AR'),(true|false)\\)").matcher(sql);
            while (ln.find()) {
                eventLines.computeIfAbsent(ln.group(1), k -> new ArrayList<>()).add(new PostingEvent.EventLine(Integer.parseInt(ln.group(2)), ln.group(3),
                        ln.group(4), ln.group(5), ln.group(6).equals("NULL") ? null : ln.group(6).replace("'", ""), Boolean.parseBoolean(ln.group(7))));
            }
        } catch (IOException e) {
            throw new IllegalStateException("run the tests from the backend directory", e);
        }
        if (eventDescriptions.size() < 15) throw new IllegalStateException("could not read the seeded events: " + eventDescriptions);
    }

    @Override public List<PostingEvent> events() {
        return eventDescriptions.entrySet().stream().map(e -> new PostingEvent(e.getKey(), e.getValue(), true, eventLines.getOrDefault(e.getKey(), List.of()))).toList();
    }
    @Override public Optional<PostingEvent> event(String code) { return events().stream().filter(e -> e.code().equals(code)).findFirst(); }

    @Override public List<DeterminationRule> rules(String eventCode) {
        return rules.values().stream().filter(r -> eventCode == null || r.eventCode().equals(eventCode))
                .sorted(Comparator.comparing(DeterminationRule::eventCode).thenComparing(DeterminationRule::accountKey).thenComparingLong(DeterminationRule::id)).toList();
    }
    @Override public Optional<DeterminationRule> rule(long id) { return Optional.ofNullable(rules.get(id)); }
    @Override public long insertRule(DeterminationRule r) {
        long id = ++seq;
        rules.put(id, new DeterminationRule(id, r.eventCode(), r.accountKey(), r.companyCode(), r.materialGroup(), r.plant(), r.partnerGroup(), r.taxCode(),
                r.accountCode(), r.description(), r.active(), r.createdAt(), r.createdBy()));
        return id;
    }
    @Override public void updateRule(long id, String accountCode, String description, boolean active) {
        DeterminationRule r = rules.get(id);
        rules.put(id, new DeterminationRule(id, r.eventCode(), r.accountKey(), r.companyCode(), r.materialGroup(), r.plant(), r.partnerGroup(), r.taxCode(),
                accountCode, description, active, r.createdAt(), r.createdBy()));
    }
    @Override public boolean ruleKeyExists(DeterminationRule r) {
        return rules.values().stream().anyMatch(x -> x.eventCode().equals(r.eventCode()) && x.accountKey().equals(r.accountKey()) && x.companyCode().equals(r.companyCode())
                && x.materialGroup().equals(r.materialGroup()) && x.plant().equals(r.plant()) && x.partnerGroup().equals(r.partnerGroup()) && x.taxCode().equals(r.taxCode()));
    }

    private static String key(String c, String m, String t, String i, String e) { return c + "|" + m + "|" + t + "|" + i + "|" + e; }
    @Override public boolean insertPostingRef(PostingRef r) {
        return refs.putIfAbsent(key(r.companyCode(), r.sourceModule(), r.sourceType(), r.sourceId(), r.businessEvent()), r) == null;
    }
    @Override public Optional<PostingRef> postingRef(String c, String m, String t, String i, String e) { return Optional.ofNullable(refs.get(key(c, m, t, i, e))); }
    @Override public Optional<PostingRef> postingRefOfEntry(String company, String entryNumber) {
        return refs.values().stream().filter(r -> r.companyCode().equals(company) && r.entryNumber().equals(entryNumber)).findFirst();
    }
}
