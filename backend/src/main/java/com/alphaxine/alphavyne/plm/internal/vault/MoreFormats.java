package com.alphaxine.alphavyne.plm.internal.vault;

import static com.alphaxine.alphavyne.plm.internal.vault.FormatAdapters.bad;
import static com.alphaxine.alphavyne.plm.internal.vault.FormatAdapters.ext;
import static com.alphaxine.alphavyne.plm.internal.vault.FormatAdapters.text;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Component;

/**
 * Further exchange formats of the vault (PLM-001): 3MF, IFC, JT, Parasolid text transmit and ACIS SAT. Each adapter reads metadata only. None of them reads geometry, so
 * none is shown in the browser viewer; that needs the converter of approval A-80. Archives are read with hard size limits and XML is scanned as text (no DOCTYPE is accepted),
 * so a hostile file can neither exhaust memory nor trigger entity expansion.
 */
public final class MoreFormats {
    private MoreFormats() {}

    /** Largest 3MF model part that is read, in bytes after decompression. */
    static final int MAX_MODEL_BYTES = 8 * 1024 * 1024;

    @Component
    public static class ThreeMf implements FormatAdapter {
        @Override public String format() { return "3MF"; }
        @Override public boolean accepts(String f) { return ext(f, "3mf"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            if (content.length < 4 || content[0] != 'P' || content[1] != 'K') throw bad(fileName, "3MF", "it is not a zip package");
            String model = null; int entries = 0;
            try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(content))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    if (++entries > 2000) throw bad(fileName, "3MF", "the package has too many entries");
                    if (e.getName().equalsIgnoreCase("3D/3dmodel.model")) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192]; int n;
                        while ((n = z.read(buf)) > 0) { out.write(buf, 0, n); if (out.size() > MAX_MODEL_BYTES) throw bad(fileName, "3MF", "the model part is larger than " + MAX_MODEL_BYTES + " bytes when unpacked"); }
                        model = out.toString(StandardCharsets.UTF_8);
                    }
                }
            } catch (IOException ex) { throw bad(fileName, "3MF", "the zip package cannot be read"); }
            if (model == null) throw bad(fileName, "3MF", "3D/3dmodel.model is missing");
            if (model.contains("<!DOCTYPE") || model.contains("<!ENTITY")) throw bad(fileName, "3MF", "a document type declaration is not allowed");
            if (!model.contains("<model")) throw bad(fileName, "3MF", "the model part has no model element");
            Map<String, Object> m = new LinkedHashMap<>();
            Matcher u = Pattern.compile("<model[^>]*\\bunit=\"([a-z]+)\"").matcher(model);
            m.put("unit", u.find() ? u.group(1) : "millimeter");
            m.put("objectCount", Pattern.compile("<object\\b").matcher(model).results().count());
            m.put("vertexCount", Pattern.compile("<vertex\\b").matcher(model).results().count());
            m.put("triangleCount", Pattern.compile("<triangle\\b").matcher(model).results().count());
            m.put("buildItems", Pattern.compile("<item\\b").matcher(model).results().count());
            Matcher t = Pattern.compile("<metadata name=\"(Title|Designer|Description)\"[^>]*>([^<]*)</metadata>").matcher(model);
            while (t.find()) m.put(t.group(1).toLowerCase(), t.group(2).trim());
            m.put("packageEntries", (long) entries);
            return m;
        }
    }

    @Component
    public static class Ifc implements FormatAdapter {
        @Override public String format() { return "IFC"; }
        @Override public boolean accepts(String f) { return ext(f, "ifc"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String t = text(content);
            if (!t.stripLeading().startsWith("ISO-10303-21;")) throw bad(fileName, "IFC", "it does not start with ISO-10303-21;");
            Matcher s = Pattern.compile("FILE_SCHEMA\\s*\\(\\s*\\(\\s*'(IFC[0-9A-Z_]*)'").matcher(t);
            if (!s.find()) throw bad(fileName, "IFC", "FILE_SCHEMA is not an IFC schema");
            if (!t.contains("END-ISO-10303-21;")) throw bad(fileName, "IFC", "it is truncated (no END-ISO-10303-21;)");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("schema", s.group(1));
            m.put("entityCount", Pattern.compile("(?m)^\\s*#\\d+\\s*=").matcher(t).results().count());
            Matcher p = Pattern.compile("(?i)IFCPROJECT\\s*\\(\\s*'[^']*'\\s*,\\s*[^,]*,\\s*'([^']*)'").matcher(t);
            if (p.find()) m.put("projectName", p.group(1));
            m.put("buildingElements", Pattern.compile("(?i)=\\s*IFC(WALL|SLAB|BEAM|COLUMN|DOOR|WINDOW|ROOF|STAIR)[A-Z]*\\s*\\(").matcher(t).results().count());
            return m;
        }
    }

    @Component
    public static class Jt implements FormatAdapter {
        @Override public String format() { return "JT"; }
        @Override public boolean accepts(String f) { return ext(f, "jt"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            if (content.length < 80) throw bad(fileName, "JT", "the 80 byte version header is missing");
            String h = new String(content, 0, 80, StandardCharsets.ISO_8859_1);
            Matcher v = Pattern.compile("^Version (\\d+)\\.(\\d+)\\s+JT").matcher(h);
            if (!v.find()) throw bad(fileName, "JT", "the version header does not read 'Version n.n JT'");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("version", v.group(1) + "." + v.group(2)); m.put("opaque", true);
            m.put("note", "Only the version header is read; the geometry needs a converter (approval A-80).");
            return m;
        }
    }

    @Component
    public static class Parasolid implements FormatAdapter {
        @Override public String format() { return "PARASOLID"; }
        @Override public boolean accepts(String f) { return ext(f, "x_t", "xmt_txt"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String t = text(content);
            if (!t.startsWith("**ABCDEFGHIJKLMNOPQRSTUVWXYZ")) throw bad(fileName, "PARASOLID", "the transmit header line is missing");
            Map<String, Object> m = new LinkedHashMap<>();
            Matcher s = Pattern.compile("SCH_(\\d+)_(\\d+)").matcher(t);
            if (s.find()) m.put("schema", "SCH_" + s.group(1) + "_" + s.group(2)); else m.put("schema", "not stated");
            m.put("partitions", Pattern.compile("\\*\\*PART\\d").matcher(t).results().count());
            m.put("opaque", true);
            return m;
        }
    }

    @Component
    public static class Sat implements FormatAdapter {
        @Override public String format() { return "ACIS_SAT"; }
        @Override public boolean accepts(String f) { return ext(f, "sat"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] content) {
            String t = text(content);
            String[] lines = t.split("\\R", 4);
            Matcher h = lines.length < 3 ? null : Pattern.compile("^\\s*(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s*$").matcher(lines[0]);
            if (h == null || !h.find()) throw bad(fileName, "ACIS_SAT", "the first line is not the four number ACIS header");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("acisVersion", Long.parseLong(h.group(1)) / 100.0);
            m.put("declaredRecords", Long.parseLong(h.group(2)));
            m.put("bodies", Pattern.compile("(?m)^-?\\d*\\s*body\\b").matcher(t).results().count());
            m.put("opaque", true);
            return m;
        }
    }
}
