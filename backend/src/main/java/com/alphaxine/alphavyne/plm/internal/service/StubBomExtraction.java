package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.plm.api.BomExtractionProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Stub BOM-extraction provider (A-224): readable rules only (name clean-up, part-number shape, generic-name doubt, merging duplicates). Not a model; sends nothing out of the network. */
@Component
public class StubBomExtraction implements BomExtractionProvider {
    private static final java.util.regex.Pattern PART = java.util.regex.Pattern.compile("^[A-Z0-9][A-Z0-9\\-_.]{2,29}$");
    private static final java.util.regex.Pattern GENERIC = java.util.regex.Pattern.compile("(?i)^(body|part|solid|mesh|node|object|shape|default|untitled)[ _-]?\\d*$");

    @Override public String id() { return "STUB"; }
    @Override public boolean external() { return false; }

    @Override
    public List<Candidate> refine(String format, String fileName, List<Candidate> in) {
        Map<String, Candidate> merged = new LinkedHashMap<>();
        for (Candidate c : in) {
            String name = c.name() == null ? "" : c.name().trim().replaceAll("\\s+", " ");
            String part = c.partNumber() == null || c.partNumber().isBlank() ? name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "-").replaceAll("^-|-$", "") : c.partNumber().trim();
            int conf = c.confidenceBp();
            List<String> notes = new ArrayList<>();
            if (!c.note().isBlank()) notes.add(c.note());
            if (PART.matcher(part).matches()) conf += 500; else { conf -= 1500; notes.add("identifier does not look like a part number"); }
            if (GENERIC.matcher(name).matches()) { conf -= 2500; notes.add("generic name from the CAD system"); }
            if (c.qty() <= 0) { conf = Math.min(conf, 2000); notes.add("quantity not determined"); }
            Candidate n = new Candidate(part, name, c.parent(), Math.max(1, c.qty()), c.level(), c.source(), Math.max(0, Math.min(10000, conf)), String.join("; ", notes));
            String key = n.parent() + "|" + n.partNumber() + "|" + n.level();
            Candidate prev = merged.get(key);
            merged.put(key, prev == null ? n : new Candidate(prev.partNumber(), prev.name(), prev.parent(), prev.qty() + n.qty(), prev.level(), prev.source(), Math.min(prev.confidenceBp(), n.confidenceBp()), prev.note().isBlank() ? "merged duplicates" : prev.note() + "; merged duplicates"));
        }
        return new ArrayList<>(merged.values());
    }
}
