package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.DefectNlpProvider;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Statistical defect-text grouping without any external service or model (QM-010, provider id {@code TFIDF}): words are lower-cased, stop words (the built-in English list plus config
 * {@code qm.nlp.stopwords}) dropped, crudely stemmed, and each description becomes a TF-IDF vector over the claims being grouped, so a word that appears in nearly every claim counts for little
 * and a rare, specific word counts for much. Two descriptions belong together when the cosine of their vectors reaches the configured similarity (single link). The cluster label is the heaviest terms.
 * It is deterministic and explainable and it is NOT a language model: it knows no synonyms and no other language than the words it is given. A real model is another provider behind the same seam (approval A-10).
 */
@Component
public class TfIdfDefectNlp implements DefectNlpProvider {
    private final ConfigApi config;

    public TfIdfDefectNlp(ConfigApi config) { this.config = config; }

    @Override public String id() { return "TFIDF"; }

    private Set<String> stop() {
        Set<String> s = new HashSet<>(LexicalDefectNlp.STOP);
        String extra = config.string(QmConfig.Keys.NLP_STOPWORDS, null);
        if (extra != null) for (String w : extra.toLowerCase().split("[,;\\s]+")) if (!w.isBlank()) s.add(LexicalDefectNlp.stem(w.trim()));
        return s;
    }

    private static List<String> terms(String text, Set<String> stop) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String w : text.toLowerCase().split("[^a-z0-9]+")) {
            if (w.length() < 3 || stop.contains(w)) continue;
            String st = LexicalDefectNlp.stem(w);
            if (!stop.contains(st)) out.add(st);
        }
        return out;
    }

    @Override
    public List<Cluster> cluster(List<String> texts, double minSimilarity) {
        int n = texts.size();
        Set<String> stop = stop();
        List<Map<String, Double>> vec = new ArrayList<>();
        Map<String, Integer> df = new HashMap<>();
        List<List<String>> toks = new ArrayList<>();
        for (String t : texts) { List<String> ts = terms(t, stop); toks.add(ts); for (String w : new HashSet<>(ts)) df.merge(w, 1, Integer::sum); }
        for (List<String> ts : toks) {
            Map<String, Integer> tf = new HashMap<>();
            for (String w : ts) tf.merge(w, 1, Integer::sum);
            Map<String, Double> v = new LinkedHashMap<>();
            double norm = 0;
            for (var e : tf.entrySet()) {
                double idf = Math.log((n + 1.0) / (df.get(e.getKey()) + 1.0)) + 1.0, wgt = (1.0 + Math.log(e.getValue())) * idf;
                v.put(e.getKey(), wgt); norm += wgt * wgt;
            }
            norm = Math.sqrt(norm);
            if (norm > 0) for (var e : v.entrySet()) e.setValue(e.getValue() / norm);
            vec.add(v);
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++) {
                double dot = 0;
                Map<String, Double> a = vec.get(i), b = vec.get(j);
                for (var e : a.entrySet()) { Double o = b.get(e.getKey()); if (o != null) dot += e.getValue() * o; }
                if (dot >= minSimilarity && dot > 0) { int x = find(parent, i), y = find(parent, j); if (x != y) parent[Math.max(x, y)] = Math.min(x, y); }
            }
        Map<Integer, List<Integer>> groups = new TreeMap<>();
        for (int i = 0; i < n; i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(i);
        List<Cluster> out = new ArrayList<>();
        for (List<Integer> g : groups.values()) {
            Map<String, Double> weight = new HashMap<>();
            for (int i : g) for (var e : vec.get(i).entrySet()) weight.merge(e.getKey(), e.getValue(), Double::sum);
            List<String> top = weight.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).limit(3).map(Map.Entry::getKey).toList();
            out.add(new Cluster(g, top));
        }
        out.sort(Comparator.comparingInt((Cluster c) -> -c.members().size()).thenComparingInt(c -> c.members().get(0)));
        return out;
    }

    private static int find(int[] p, int x) { while (p[x] != x) { p[x] = p[p[x]]; x = p[x]; } return x; }
}
