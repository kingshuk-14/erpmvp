package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.qm.api.DefectNlpProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/** Stub NLP provider: stop-word removal, crude stemming and single-link grouping on word-set (Jaccard) similarity. Deterministic; NOT a trained language model. */
@Component
public class LexicalDefectNlp implements DefectNlpProvider {
    static final Set<String> STOP = Set.of("the", "and", "for", "with", "that", "this", "was", "were", "has", "have", "had", "not", "are", "from", "after", "when", "while", "very", "also", "been", "unit", "customer", "reported", "found", "its", "into", "than", "then", "but", "within", "again", "which", "there");

    @Override public String id() { return "STUB"; }

    static String stem(String w) {
        for (String suf : new String[] {"ing", "ed", "es", "s"}) if (w.length() > suf.length() + 3 && w.endsWith(suf)) { w = w.substring(0, w.length() - suf.length()); break; }
        if (w.length() > 4 && (w.endsWith("e") || w.endsWith("y"))) w = w.substring(0, w.length() - 1);
        return w;
    }

    static Set<String> tokens(String text) {
        Set<String> out = new LinkedHashSet<>();
        if (text == null) return out;
        for (String w : text.toLowerCase().split("[^a-z0-9]+")) if (w.length() >= 3 && !STOP.contains(w)) out.add(stem(w));
        return out;
    }

    @Override
    public List<Cluster> cluster(List<String> texts, double minSimilarity) {
        int n = texts.size();
        List<Set<String>> tok = new ArrayList<>();
        for (String t : texts) tok.add(tokens(t));
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++) {
                Set<String> inter = new LinkedHashSet<>(tok.get(i)); inter.retainAll(tok.get(j));
                int union = tok.get(i).size() + tok.get(j).size() - inter.size();
                if (union > 0 && (double) inter.size() / union >= minSimilarity) { int a = find(parent, i), b = find(parent, j); if (a != b) parent[Math.max(a, b)] = Math.min(a, b); }
            }
        Map<Integer, List<Integer>> groups = new TreeMap<>();
        for (int i = 0; i < n; i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(i);
        List<Cluster> out = new ArrayList<>();
        for (List<Integer> g : groups.values()) {
            Map<String, Integer> df = new HashMap<>();
            for (int i : g) for (String t : tok.get(i)) df.merge(t, 1, Integer::sum);
            List<String> terms = df.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(3).map(Map.Entry::getKey).toList();
            out.add(new Cluster(g, terms));
        }
        out.sort(Comparator.comparingInt((Cluster c) -> -c.members().size()).thenComparingInt(c -> c.members().get(0)));
        return out;
    }

    private static int find(int[] p, int x) { while (p[x] != x) { p[x] = p[p[x]]; x = p[x]; } return x; }
}
