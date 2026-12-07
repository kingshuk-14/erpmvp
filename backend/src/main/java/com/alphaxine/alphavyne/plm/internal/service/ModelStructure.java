package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.plm.api.BomExtractionProvider.Candidate;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic reader of the product structure carried by a model file (PLM-009): STEP product definitions and next-assembly-usage occurrences (AP203/AP214/AP242), the node tree of a
 * glTF file (names, children, extras) and the object groups of an OBJ file. It reads names and identifiers only, never geometry, and reports what it could not find rather than guessing.
 */
public final class ModelStructure {
    private ModelStructure() {}

    public record Result(List<Candidate> candidates, List<String> notes) {}

    public static Result read(String format, String fileName, byte[] content) {
        return switch (format) {
            case "STEP" -> step(new String(content, StandardCharsets.ISO_8859_1));
            case "GLTF" -> gltf(fileName, content);
            case "OBJ" -> obj(new String(content, StandardCharsets.ISO_8859_1));
            default -> throw new PlatformException.Invalid("A bill of material can be read from STEP, glTF and OBJ models; " + format + " carries no readable structure here (native CAD needs a converter, approval A-80).");
        };
    }

    // ---- STEP --------------------------------------------------------------------------------------------------------------------------------

    private static final Pattern ENTITY = Pattern.compile("#(\\d+)\\s*=\\s*([A-Z_0-9]+)\\s*\\((.*?)\\)\\s*;", Pattern.DOTALL);

    private static List<String> args(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int depth = 0; boolean str = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (str) { cur.append(c); if (c == '\'') { if (i + 1 < s.length() && s.charAt(i + 1) == '\'') { cur.append('\''); i++; } else str = false; } continue; }
            if (c == '\'') { str = true; cur.append(c); continue; }
            if (c == '(') depth++; else if (c == ')') depth--;
            if (c == ',' && depth == 0) { out.add(cur.toString().trim()); cur.setLength(0); } else cur.append(c);
        }
        out.add(cur.toString().trim());
        return out;
    }

    private static String unq(String s) { return s != null && s.length() >= 2 && s.startsWith("'") && s.endsWith("'") ? s.substring(1, s.length() - 1).replace("''", "'") : s == null ? "" : s; }

    static Result step(String t) {
        int d = t.indexOf("DATA;");
        Map<String, String[]> e = new LinkedHashMap<>();   // id -> {type, args}
        Matcher m = ENTITY.matcher(d < 0 ? t : t.substring(d));
        while (m.find()) e.put(m.group(1), new String[] {m.group(2), m.group(3)});
        Map<String, String[]> product = new LinkedHashMap<>();   // product id -> {partNumber, name}
        Map<String, String> formation = new LinkedHashMap<>(), definition = new LinkedHashMap<>();   // formation -> product ; definition -> formation
        for (var en : e.entrySet()) {
            String type = en.getValue()[0];
            List<String> a = args(en.getValue()[1]);
            if (type.equals("PRODUCT") && a.size() >= 2) product.put(en.getKey(), new String[] {unq(a.get(0)), unq(a.get(1))});
            else if (type.startsWith("PRODUCT_DEFINITION_FORMATION") && a.size() >= 3) formation.put(en.getKey(), a.get(2).trim().replace("#", ""));
            else if (type.equals("PRODUCT_DEFINITION") && a.size() >= 3) definition.put(en.getKey(), a.get(2).trim().replace("#", ""));
        }
        if (product.isEmpty()) throw new PlatformException.Invalid("The STEP file has no PRODUCT entity: there is no product structure to read.");
        Map<String, Map<String, Long>> children = new LinkedHashMap<>();   // parent product id -> child product id -> count
        java.util.Set<String> isChild = new java.util.LinkedHashSet<>();
        for (var en : e.entrySet()) {
            if (!en.getValue()[0].equals("NEXT_ASSEMBLY_USAGE_OCCURRENCE")) continue;
            List<String> a = args(en.getValue()[1]);
            if (a.size() < 5) continue;
            String p = productOf(a.get(3), definition, formation), c = productOf(a.get(4), definition, formation);
            if (p == null || c == null) continue;
            children.computeIfAbsent(p, k -> new LinkedHashMap<>()).merge(c, 1L, Long::sum);
            isChild.add(c);
        }
        List<String> notes = new ArrayList<>();
        List<Candidate> out = new ArrayList<>();
        if (children.isEmpty()) {
            notes.add("No assembly usage occurrences (NEXT_ASSEMBLY_USAGE_OCCURRENCE) were found: the file lists " + product.size() + " product(s) without a structure. They are listed flat; confirm the structure by hand.");
            boolean first = true;
            String root = null;
            for (String[] p : product.values()) {
                if (first) { out.add(new Candidate(p[0], p[1], null, 1, 0, "STEP_PRODUCT", 5000, "")); root = p[0]; first = false; }
                else out.add(new Candidate(p[0], p[1], root, 1, 1, "STEP_PRODUCT", 3000, "structure not in the file"));
            }
            return new Result(out, notes);
        }
        List<String> roots = new ArrayList<>();
        for (String p : children.keySet()) if (!isChild.contains(p)) roots.add(p);
        if (roots.size() != 1) notes.add(roots.isEmpty() ? "The assembly structure is circular." : roots.size() + " top-level assemblies were found; all are listed.");
        for (String r : roots) walk(r, null, 1, 0, product, children, out, new java.util.LinkedHashSet<>(), notes);
        return new Result(out, notes);
    }

    private static String productOf(String ref, Map<String, String> definition, Map<String, String> formation) {
        String d = ref.replace("#", "").trim();
        String f = definition.get(d);
        return f == null ? null : formation.get(f);
    }

    private static void walk(String id, String parentPart, long qty, int level, Map<String, String[]> product, Map<String, Map<String, Long>> children, List<Candidate> out, java.util.Set<String> path, List<String> notes) {
        String[] p = product.get(id);
        if (p == null || out.size() > 5000) return;
        out.add(new Candidate(p[0], p[1], parentPart, qty, level, "STEP_NAUO", 9000, ""));
        if (!path.add(id)) { notes.add("Circular reference at " + p[0] + "."); return; }
        for (var c : children.getOrDefault(id, Map.of()).entrySet()) walk(c.getKey(), p[0], c.getValue(), level + 1, product, children, out, path, notes);
        path.remove(id);
    }

    // ---- glTF --------------------------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static Result gltf(String fileName, byte[] c) {
        String json;
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".glb")) {
            ByteBuffer b = ByteBuffer.wrap(c).order(ByteOrder.LITTLE_ENDIAN);
            json = new String(c, 20, b.getInt(12), StandardCharsets.UTF_8);
        } else json = new String(c, StandardCharsets.UTF_8);
        Object root;
        try { root = com.alphaxine.alphavyne.platform.common.Json.parse(json); } catch (RuntimeException ex) { throw new PlatformException.Invalid("The glTF JSON cannot be read: " + ex.getMessage()); }
        Map<String, Object> g = root instanceof Map<?, ?> mm ? (Map<String, Object>) mm : Map.of();
        List<Map<String, Object>> nodes = new ArrayList<>();
        if (g.get("nodes") instanceof List<?> l) for (Object o : l) nodes.add(o instanceof Map<?, ?> m2 ? (Map<String, Object>) m2 : Map.of());
        if (nodes.isEmpty()) throw new PlatformException.Invalid("The glTF file has no nodes.");
        List<Integer> roots = new ArrayList<>();
        if (g.get("scenes") instanceof List<?> sc && !sc.isEmpty() && sc.get(0) instanceof Map<?, ?> s0 && s0.get("nodes") instanceof List<?> rn) for (Object o : rn) roots.add(((Number) o).intValue());
        if (roots.isEmpty()) { java.util.Set<Integer> kids = new java.util.HashSet<>(); for (var n : nodes) if (n.get("children") instanceof List<?> cl) for (Object o : cl) kids.add(((Number) o).intValue()); for (int i = 0; i < nodes.size(); i++) if (!kids.contains(i)) roots.add(i); }
        List<String> notes = new ArrayList<>();
        List<Candidate> out = new ArrayList<>();
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (int r : roots) glNode(r, null, 0, nodes, out, seen, 0);
        // identical siblings (same name after stripping instance suffixes under the same parent) are merged into one line with a quantity
        Map<String, Candidate> merged = new LinkedHashMap<>();
        for (Candidate cd : out) {
            String key = cd.parent() + "|" + cd.partNumber() + "|" + cd.level();
            Candidate prev = merged.get(key);
            merged.put(key, prev == null ? cd : new Candidate(prev.partNumber(), prev.name(), prev.parent(), prev.qty() + cd.qty(), prev.level(), prev.source(), prev.confidenceBp(), prev.note()));
        }
        if (merged.size() < out.size()) notes.add((out.size() - merged.size()) + " repeated instance(s) were merged into quantities.");
        if (g.get("scenes") instanceof List<?> sc && sc.size() > 1) notes.add("The file has " + sc.size() + " scenes; the first was read.");
        return new Result(new ArrayList<>(merged.values()), notes);
    }

    @SuppressWarnings("unchecked")
    private static void glNode(int i, String parent, int level, List<Map<String, Object>> nodes, List<Candidate> out, Map<String, Integer> guard, int depth) {
        if (i < 0 || i >= nodes.size() || depth > 40 || out.size() > 5000) return;
        Map<String, Object> n = nodes.get(i);
        String name = n.get("name") == null ? "node-" + i : String.valueOf(n.get("name"));
        String base = name.replaceAll("[._ -]?\\(?\\d+\\)?$", "").replaceAll(":\\d+$", "");
        if (base.isBlank()) base = name;
        String part = base;
        String note = "";
        int conf = 6000;
        if (n.get("extras") instanceof Map<?, ?> ex) {
            Object pn = ((Map<String, Object>) ex).get("partNumber");
            if (pn != null && !String.valueOf(pn).isBlank()) { part = String.valueOf(pn); conf = 9000; }
        }
        if (!n.containsKey("children") && n.get("mesh") == null) { conf = Math.min(conf, 3000); note = "empty node (no mesh, no children)"; }
        out.add(new Candidate(part, base, parent, 1, level, "GLTF_NODE", conf, note));
        if (n.get("children") instanceof List<?> cl) for (Object o : cl) glNode(((Number) o).intValue(), part, level + 1, nodes, out, guard, depth + 1);
    }

    // ---- OBJ ---------------------------------------------------------------------------------------------------------------------------------

    static Result obj(String text) {
        List<Candidate> out = new ArrayList<>();
        Map<String, Long> names = new LinkedHashMap<>();
        for (String line : text.split("\r?\n")) {
            String l = line.trim();
            if ((l.startsWith("o ") || l.startsWith("g ")) && l.length() > 2) {
                String name = l.substring(2).trim().replaceAll("[._ -]?\\(?\\d+\\)?$", "");
                names.merge(name.isBlank() ? l.substring(2).trim() : name, 1L, Long::sum);
            }
        }
        if (names.isEmpty()) throw new PlatformException.Invalid("The OBJ file has no named objects or groups (o / g lines): there is no part structure to read.");
        out.add(new Candidate("", "Assembly (from OBJ)", null, 1, 0, "OBJ_GROUP", 4000, "the file does not name the assembly"));
        for (var e : names.entrySet()) out.add(new Candidate(e.getKey(), e.getKey(), "", e.getValue(), 1, "OBJ_GROUP", 5000, "a flat list of objects; no structure in the file"));
        return new Result(out, List.of("OBJ has no assembly structure: objects are listed flat."));
    }
}
