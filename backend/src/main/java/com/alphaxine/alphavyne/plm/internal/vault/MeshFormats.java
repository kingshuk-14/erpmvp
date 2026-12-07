package com.alphaxine.alphavyne.plm.internal.vault;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Viewer-friendly formats (PLM-005): STL (ASCII and binary), Wavefront OBJ, glTF 2.0 (.gltf JSON and .glb) and common images. They need no CAD licence: the browser viewer draws them
 * directly. Each adapter checks the bytes really are that format and reads counts and the bounding box (in the file's own units, which these formats do not declare).
 */
public final class MeshFormats {
    private MeshFormats() {}

    static final class Box {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        long points;
        void add(double x, double y, double z) {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
            minX = Math.min(minX, x); minY = Math.min(minY, y); minZ = Math.min(minZ, z); maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); maxZ = Math.max(maxZ, z); points++;
        }
        void into(Map<String, Object> m) {
            if (points == 0) return;
            m.put("bboxMin", java.util.List.of(r(minX), r(minY), r(minZ))); m.put("bboxMax", java.util.List.of(r(maxX), r(maxY), r(maxZ)));
            m.put("size", java.util.List.of(r(maxX - minX), r(maxY - minY), r(maxZ - minZ)));
        }
        private static double r(double v) { return Math.round(v * 1000.0) / 1000.0; }
    }

    // ---- STL ---------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Stl implements FormatAdapter {
        @Override public String format() { return "STL"; }
        @Override public boolean accepts(String f) { return FormatAdapters.ext(f, "stl"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] c) {
            Map<String, Object> m = new LinkedHashMap<>();
            Box box = new Box();
            long tri;
            if (isBinary(c)) {
                ByteBuffer b = ByteBuffer.wrap(c).order(ByteOrder.LITTLE_ENDIAN);
                tri = Integer.toUnsignedLong(b.getInt(80));
                for (int i = 0; i < tri; i++) {
                    int o = 84 + i * 50 + 12;
                    for (int v = 0; v < 3; v++) box.add(b.getFloat(o + v * 12), b.getFloat(o + v * 12 + 4), b.getFloat(o + v * 12 + 8));
                }
                m.put("encoding", "binary");
            } else {
                String t = FormatAdapters.text(c);
                if (!t.stripLeading().startsWith("solid")) throw FormatAdapters.bad(fileName, "STL", "it starts with neither 'solid' (ASCII) nor a binary header with a matching triangle count");
                Matcher v = Pattern.compile("(?m)^\\s*vertex\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)").matcher(t);
                long n = 0;
                try { while (v.find()) { box.add(Double.parseDouble(v.group(1)), Double.parseDouble(v.group(2)), Double.parseDouble(v.group(3))); n++; } }
                catch (NumberFormatException e) { throw FormatAdapters.bad(fileName, "STL", "a vertex coordinate is not a number"); }
                if (n == 0 || n % 3 != 0) throw FormatAdapters.bad(fileName, "STL", "the vertex count " + n + " is not a positive multiple of 3");
                if (!t.contains("endsolid")) throw FormatAdapters.bad(fileName, "STL", "it is truncated (no endsolid)");
                tri = n / 3;
                m.put("encoding", "ascii");
            }
            if (tri == 0) throw FormatAdapters.bad(fileName, "STL", "it has no triangles");
            m.put("triangles", tri);
            box.into(m);
            return m;
        }
        static boolean isBinary(byte[] c) {
            if (c.length < 84) return false;
            long tri = Integer.toUnsignedLong(ByteBuffer.wrap(c).order(ByteOrder.LITTLE_ENDIAN).getInt(80));
            return 84 + tri * 50 == c.length;
        }
    }

    // ---- OBJ ---------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Obj implements FormatAdapter {
        @Override public String format() { return "OBJ"; }
        @Override public boolean accepts(String f) { return FormatAdapters.ext(f, "obj"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] c) {
            long v = 0, f = 0, groups = 0;
            Box box = new Box();
            java.util.List<String> names = new java.util.ArrayList<>();
            for (String line : FormatAdapters.text(c).split("\r?\n")) {
                String l = line.trim();
                if (l.startsWith("v ")) {
                    String[] p = l.split("\\s+");
                    if (p.length < 4) throw FormatAdapters.bad(fileName, "OBJ", "a vertex line has fewer than three coordinates");
                    try { box.add(Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])); } catch (NumberFormatException e) { throw FormatAdapters.bad(fileName, "OBJ", "a vertex coordinate is not a number"); }
                    v++;
                } else if (l.startsWith("f ")) f++;
                else if ((l.startsWith("o ") || l.startsWith("g ")) && l.length() > 2) { groups++; if (names.size() < 50) names.add(l.substring(2).trim()); }
            }
            if (v == 0 || f == 0) throw FormatAdapters.bad(fileName, "OBJ", "it has no vertices or no faces");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("vertices", v); m.put("faces", f); m.put("objects", groups); m.put("objectNames", names);
            box.into(m);
            return m;
        }
    }

    // ---- glTF ----------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Gltf implements FormatAdapter {
        @Override public String format() { return "GLTF"; }
        @Override public boolean accepts(String f) { return FormatAdapters.ext(f, "gltf", "glb"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] c) {
            String json;
            Map<String, Object> m = new LinkedHashMap<>();
            if (fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".glb")) {
                if (c.length < 20 || c[0] != 'g' || c[1] != 'l' || c[2] != 'T' || c[3] != 'F') throw FormatAdapters.bad(fileName, "GLTF", "a .glb file starts with the magic 'glTF'");
                ByteBuffer b = ByteBuffer.wrap(c).order(ByteOrder.LITTLE_ENDIAN);
                if (b.getInt(4) != 2) throw FormatAdapters.bad(fileName, "GLTF", "only glTF version 2 is supported");
                int len = b.getInt(12);
                if (len < 2 || 20 + len > c.length || b.getInt(16) != 0x4E4F534A) throw FormatAdapters.bad(fileName, "GLTF", "the first chunk is not JSON or is truncated");
                json = new String(c, 20, len, StandardCharsets.UTF_8);
                m.put("container", "glb");
            } else { json = new String(c, StandardCharsets.UTF_8); m.put("container", "gltf"); }
            String t = json.stripLeading();
            if (!t.startsWith("{")) throw FormatAdapters.bad(fileName, "GLTF", "the content is not a JSON object");
            Matcher ver = Pattern.compile("\"version\"\\s*:\\s*\"(\\d+)\\.").matcher(json);
            if (!ver.find() || !ver.group(1).equals("2")) throw FormatAdapters.bad(fileName, "GLTF", "asset.version 2.x is required");
            Map<String, Object> g;
            try { g = com.alphaxine.alphavyne.platform.common.Json.parseObject(json); } catch (RuntimeException ex) { throw FormatAdapters.bad(fileName, "GLTF", "the JSON cannot be parsed"); }
            for (String k : new String[] {"meshes", "nodes", "materials", "buffers"}) m.put(k, g.get(k) instanceof java.util.List<?> l ? (long) l.size() : 0L);
            if (json.contains("\"uri\"") && Pattern.compile("\"uri\"\\s*:\\s*\"(?!data:)").matcher(json).find()) m.put("externalFiles", true);
            return m;
        }
        /** Number of entries of a top-level array by a cheap scan (objects at depth one of the array); exact counts are not needed for metadata. */
        private static long count(String json, String key) {
            int i = json.indexOf("\"" + key + "\"");
            if (i < 0) return 0;
            int a = json.indexOf('[', i);
            if (a < 0) return 0;
            int depth = 0; long n = 0; boolean str = false;
            for (int k = a; k < json.length(); k++) {
                char ch = json.charAt(k);
                if (str) { if (ch == '\\') k++; else if (ch == '"') str = false; continue; }
                if (ch == '"') { str = true; continue; }
                if (ch == '{' || ch == '[') { depth++; if (ch == '{' && depth == 2) n++; }
                else if (ch == '}' || ch == ']') { depth--; if (depth == 0) break; }
            }
            return n;
        }
    }

    // ---- images --------------------------------------------------------------------------------------------------------------------------------

    @Component
    public static class Image implements FormatAdapter {
        @Override public String format() { return "IMAGE"; }
        @Override public boolean accepts(String f) { return FormatAdapters.ext(f, "png", "jpg", "jpeg", "gif", "svg"); }
        @Override public Map<String, Object> metadata(String fileName, byte[] c) {
            String n = fileName.toLowerCase(java.util.Locale.ROOT);
            Map<String, Object> m = new LinkedHashMap<>();
            if (n.endsWith(".png")) {
                if (c.length < 24 || (c[0] & 0xff) != 0x89 || c[1] != 'P' || c[2] != 'N' || c[3] != 'G') throw FormatAdapters.bad(fileName, "PNG", "the PNG signature is missing");
                ByteBuffer b = ByteBuffer.wrap(c).order(ByteOrder.BIG_ENDIAN);
                m.put("type", "png"); m.put("width", (long) b.getInt(16)); m.put("height", (long) b.getInt(20));
            } else if (n.endsWith(".jpg") || n.endsWith(".jpeg")) {
                if (c.length < 4 || (c[0] & 0xff) != 0xff || (c[1] & 0xff) != 0xd8) throw FormatAdapters.bad(fileName, "JPEG", "the JPEG start marker is missing");
                m.put("type", "jpeg");
            } else if (n.endsWith(".gif")) {
                if (c.length < 10 || c[0] != 'G' || c[1] != 'I' || c[2] != 'F') throw FormatAdapters.bad(fileName, "GIF", "the GIF signature is missing");
                m.put("type", "gif");
            } else {
                String t = FormatAdapters.text(c).toLowerCase(java.util.Locale.ROOT);
                if (!t.contains("<svg")) throw FormatAdapters.bad(fileName, "SVG", "no <svg> element");
                m.put("type", "svg");
                if (t.contains("<script") || t.contains("onload=") || t.contains("javascript:")) m.put("activeContent", true);
            }
            return m;
        }
    }
}
