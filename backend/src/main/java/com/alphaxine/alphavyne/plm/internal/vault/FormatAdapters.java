package com.alphaxine.alphavyne.plm.internal.vault;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** The built-in exchange-format adapters: STEP (ISO 10303-21), IGES, DXF (ASCII), PDF, and opaque native CAD files. Parsers are small and read headers and counts only. */
public final class FormatAdapters {
    private FormatAdapters() {}

    static boolean ext(String fileName, String... exts) {
        String n = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        for (String e : exts) if (n.endsWith("." + e)) return true;
        return false;
    }

    static String text(byte[] c) { return new String(c, StandardCharsets.ISO_8859_1); }

    static PlatformException bad(String fileName, String format, String why) { return new PlatformException.Invalid(fileName + " is not a valid " + format + " file: " + why); }

    // ---- STEP ------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Step implements FormatAdapter {
        private static final Pattern ENTITY = Pattern.compile("(?m)^\\s*#\\d+\\s*=");
        private static final Pattern PRODUCT = Pattern.compile("(?i)PRODUCT\\s*\\(\\s*'([^']*)'\\s*,\\s*'([^']*)'");
        @Override public String format() { return "STEP"; }
        @Override public boolean accepts(String f) { return ext(f, "stp", "step", "p21"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String t = text(content);
            if (!t.stripLeading().startsWith("ISO-10303-21;")) throw bad(fileName, "STEP", "it does not start with ISO-10303-21;");
            int h = t.indexOf("HEADER;"), e = t.indexOf("ENDSEC;"), d = t.indexOf("DATA;");
            if (h < 0 || e < h || d < e) throw bad(fileName, "STEP", "the HEADER or DATA section is missing");
            if (!t.contains("END-ISO-10303-21;")) throw bad(fileName, "STEP", "it is truncated (no END-ISO-10303-21;)");
            String header = t.substring(h, e);
            Map<String, Object> m = new LinkedHashMap<>();
            Matcher fn = Pattern.compile("(?s)FILE_NAME\\s*\\(\\s*'([^']*)'\\s*,\\s*'([^']*)'\\s*,\\s*\\((.*?)\\)\\s*,\\s*\\((.*?)\\)\\s*,\\s*'([^']*)'\\s*,\\s*'([^']*)'").matcher(header);
            if (fn.find()) { m.put("modelName", fn.group(1)); m.put("created", fn.group(2)); m.put("author", fn.group(3).replace("'", "").trim()); m.put("organisation", fn.group(4).replace("'", "").trim()); m.put("preprocessor", fn.group(5)); m.put("originatingSystem", fn.group(6)); }
            Matcher fs = Pattern.compile("(?s)FILE_SCHEMA\\s*\\(\\s*\\(\\s*'([^']*)'").matcher(header);
            if (fs.find()) m.put("schema", fs.group(1).trim());
            String data = t.substring(d);
            long n = ENTITY.matcher(data).results().count();
            m.put("entityCount", n);
            List<String> products = new ArrayList<>();
            Matcher pm = PRODUCT.matcher(data);
            while (pm.find() && products.size() < 50) products.add(pm.group(1) + (pm.group(2).isEmpty() ? "" : " (" + pm.group(2) + ")"));
            m.put("products", products);
            m.put("productCount", (long) products.size());
            return m;
        }
    }

    // ---- IGES ------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Iges implements FormatAdapter {
        @Override public String format() { return "IGES"; }
        @Override public boolean accepts(String f) { return ext(f, "igs", "iges"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String[] lines = text(content).split("\r?\n");
            long s = 0, g = 0, d = 0, p = 0; String t = null;
            StringBuilder glob = new StringBuilder();
            for (String l : lines) {
                if (l.isBlank()) continue;
                if (l.length() < 73) throw bad(fileName, "IGES", "records are fixed 80-column lines");
                switch (l.charAt(72)) {
                    case 'S' -> s++;
                    case 'G' -> { g++; glob.append(l, 0, 72); }
                    case 'D' -> d++;
                    case 'P' -> p++;
                    case 'T' -> t = l;
                    default -> throw bad(fileName, "IGES", "unknown section letter '" + l.charAt(72) + "'");
                }
            }
            if (t == null || g == 0 || d == 0) throw bad(fileName, "IGES", "a Global, Directory or Terminate section is missing");
            long ts = Long.parseLong(t.substring(1, 8).trim()), tg = Long.parseLong(t.substring(9, 16).trim()), td = Long.parseLong(t.substring(17, 24).trim()), tp = Long.parseLong(t.substring(25, 32).trim());
            if (ts != s || tg != g || td != d || tp != p) throw bad(fileName, "IGES", "the Terminate counts S" + ts + " G" + tg + " D" + td + " P" + tp + " do not match the file S" + s + " G" + g + " D" + d + " P" + p);
            List<String> gp = globalParams(glob.toString());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("productId", at(gp, 2)); m.put("modelName", at(gp, 3)); m.put("originatingSystem", at(gp, 4)); m.put("preprocessor", at(gp, 5));
            m.put("units", at(gp, 14)); m.put("created", at(gp, 17)); m.put("author", at(gp, 20)); m.put("organisation", at(gp, 21)); m.put("specVersion", at(gp, 22));
            m.put("entityCount", d / 2); m.put("directoryRecords", d); m.put("parameterRecords", p);
            return m;
        }
        private static String at(List<String> l, int i) { return i < l.size() ? l.get(i) : ""; }
        /** Global section: the first two parameters are the delimiters (defaults , and ;), strings are Hollerith (nHtext). */
        static List<String> globalParams(String g) {
            char pd = ',', rd = ';';
            int i = 0;
            String s = g;
            if (s.startsWith(",")) { i = 1; if (s.startsWith(",,")) i = 2; } else if (s.startsWith("1H")) { pd = s.charAt(2); i = 3; if (s.startsWith("1H" + pd + pd + "1H")) { rd = s.charAt(6); i = 8; } }
            List<String> out = new ArrayList<>(List.of(String.valueOf(pd), String.valueOf(rd)));
            StringBuilder cur = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i);
                if (Character.isDigit(c) && cur.length() == 0) {
                    int j = i; while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
                    if (j < s.length() && s.charAt(j) == 'H') { int n = Integer.parseInt(s.substring(i, j)); int end = Math.min(s.length(), j + 1 + n); cur.append(s, j + 1, end); i = end; continue; }
                }
                if (c == pd || c == rd) { out.add(cur.toString().trim()); cur.setLength(0); if (c == rd) break; i++; continue; }
                cur.append(c); i++;
            }
            if (cur.length() > 0) out.add(cur.toString().trim());
            return out;
        }
    }

    // ---- DXF -------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Dxf implements FormatAdapter {
        @Override public String format() { return "DXF"; }
        @Override public boolean accepts(String f) { return ext(f, "dxf"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String[] l = text(content).split("\r?\n");
            if (l.length < 6 || !l[0].trim().equals("0") || !l[1].trim().equals("SECTION")) throw bad(fileName, "DXF", "an ASCII DXF starts with the group pair 0 / SECTION");
            Map<String, Object> m = new LinkedHashMap<>();
            Map<String, Long> types = new LinkedHashMap<>();
            List<String> layers = new ArrayList<>();
            String section = null, var = null; boolean sawEof = false, inLayerTable = false;
            for (int i = 0; i + 1 < l.length; i += 2) {
                String code = l[i].trim(), val = l[i + 1].trim();
                if (code.equals("0")) {
                    if (val.equals("EOF")) { sawEof = true; break; }
                    if (val.equals("ENDSEC")) { section = null; inLayerTable = false; continue; }
                    if (val.equals("TABLE")) { inLayerTable = false; continue; }
                    if (val.equals("ENDTAB")) { inLayerTable = false; continue; }
                    if (val.equals("SECTION")) continue;
                    if ("ENTITIES".equals(section)) types.merge(val, 1L, Long::sum);
                    if ("TABLES".equals(section) && val.equals("LAYER")) inLayerTable = true;
                    continue;
                }
                if (code.equals("2") && "SECTION".equals(i > 1 ? l[i - 1].trim() : "") && section == null) { section = val; continue; }
                if (code.equals("2") && inLayerTable) { layers.add(val); inLayerTable = false; continue; }
                if ("HEADER".equals(section)) {
                    if (code.equals("9")) var = val;
                    else if (var != null) {
                        if (var.equals("$ACADVER")) m.put("version", val);
                        else if (var.equals("$INSUNITS")) m.put("insUnits", val);
                        else if (var.equals("$EXTMIN") || var.equals("$EXTMAX")) m.merge(var.toLowerCase(Locale.ROOT).substring(1), code + "=" + val, (a, b) -> a + " " + b);
                        var = var.equals("$EXTMIN") || var.equals("$EXTMAX") ? var : null;
                    }
                }
            }
            if (!sawEof) throw bad(fileName, "DXF", "it is truncated (no EOF marker)");
            long total = types.values().stream().mapToLong(Long::longValue).sum();
            m.put("entityCount", total); m.put("entityTypes", types); m.put("layers", layers);
            return m;
        }
    }

    // ---- PDF -------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Pdf implements FormatAdapter {
        @Override public String format() { return "PDF"; }
        @Override public boolean accepts(String f) { return ext(f, "pdf"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String t = text(content);
            if (!t.startsWith("%PDF-")) throw bad(fileName, "PDF", "it does not start with %PDF-");
            if (!t.contains("%%EOF")) throw bad(fileName, "PDF", "it is truncated (no %%EOF)");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("version", t.substring(5, Math.min(t.length(), 8)).trim());
            m.put("pages", Pattern.compile("/Type\\s*/Page(?![s\\w])").matcher(t).results().count());
            for (String k : new String[] {"Title", "Author", "Producer", "Creator"}) { Matcher mm = Pattern.compile("/" + k + "\\s*\\(([^)]*)\\)").matcher(t); if (mm.find()) m.put(k.toLowerCase(Locale.ROOT), mm.group(1)); }
            m.put("encrypted", t.contains("/Encrypt"));
            return m;
        }
    }

    // ---- native CAD files (opaque) ----------------------------------------------------------------------------------------------------------

    /** Native files of major CAD systems are stored as opaque, hashed revisions; nothing is read from them without a converter (approvals A-80). */
    @Component
    public static class NativeCad implements FormatAdapter {
        static final Map<String, String> SYSTEMS = Map.ofEntries(Map.entry("sldprt", "SolidWorks part"), Map.entry("sldasm", "SolidWorks assembly"), Map.entry("catpart", "CATIA part"), Map.entry("catproduct", "CATIA product"),
                Map.entry("prt", "Siemens NX / Creo part"), Map.entry("asm", "Creo / Solid Edge assembly"), Map.entry("ipt", "Autodesk Inventor part"), Map.entry("iam", "Autodesk Inventor assembly"),
                Map.entry("dwg", "AutoCAD drawing"), Map.entry("par", "Solid Edge part"), Map.entry("3dm", "Rhino model"), Map.entry("f3d", "Fusion 360 design"));
        @Override public String format() { return "NATIVE_CAD"; }
        @Override public boolean accepts(String f) { return SYSTEMS.keySet().stream().anyMatch(e -> ext(f, e)); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String n = fileName.toLowerCase(Locale.ROOT);
            String sys = SYSTEMS.entrySet().stream().filter(e -> n.endsWith("." + e.getKey())).map(Map.Entry::getValue).findFirst().orElse("native CAD");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("originatingSystem", sys); m.put("opaque", true); m.put("note", "Stored unread; export STEP, IGES or DXF for metadata, or configure a converter (approvals A-80).");
            return m;
        }
    }
}
