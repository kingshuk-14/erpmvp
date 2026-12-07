package com.alphaxine.alphavyne.platform.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Enforces the modular-monolith rules from docs/ARCHITECTURE.md section 2 by reading the import statements and SQL string
 * literals of src/main/java (ArchUnit could not be resolved offline; this is a deliberate, smaller substitute):
 *   1. a module imports another module only through its {@code api} package (platform.common and platform.security are the shared kernel);
 *   2. {@code api} packages never import any {@code internal} package;
 *   3. nobody imports the {@code app} wiring package;
 *   4. module dependencies form a DAG;
 *   5. SQL in a module only touches its own schema.
 */
class ModuleBoundaryTest {
    static final String ROOT = "com.alphaxine.alphavyne.";
    static final Path SRC = Path.of("src/main/java/com/alphaxine/alphavyne");
    static final Pattern IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?(com\\.alphaxine\\.alphavyne\\.[\\w.]+);", Pattern.MULTILINE);
    static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"");
    static final Pattern SQL_WORD = Pattern.compile("\\b(SELECT|INSERT|UPDATE|DELETE|FROM|JOIN)\\b");
    /** Module (first one or two package segments) to its PostgreSQL schema. */
    static final Map<String, String> SCHEMA = Map.ofEntries(Map.entry("fi", "fi"), Map.entry("platform.audit", "audit"), Map.entry("platform.masterdata", "masterdata"),
            Map.entry("platform.numbering", "numbering"), Map.entry("platform.iam", "iam"), Map.entry("platform.org", "org"), Map.entry("platform.config", "config"),
            Map.entry("platform.documents", "documents"), Map.entry("platform.workflow", "workflow"), Map.entry("platform.events", "events"),
            Map.entry("mm", "mm"), Map.entry("wm", "wm"), Map.entry("src", "src"), Map.entry("crm", "crm"), Map.entry("sd", "sd"), Map.entry("plm", "plm"),
            Map.entry("pp", "pp"), Map.entry("qm", "qm"), Map.entry("co", "co"), Map.entry("pm", "pm"), Map.entry("ps", "ps"), Map.entry("hcm", "hcm"),
            Map.entry("ewm", "ewm"), Map.entry("tm", "tm"), Map.entry("platform.migration", "migration"));

    record Ref(String module, String layer) {}

    /** "fi.internal.domain.X" -> (fi, internal); "platform.iam.api.X" -> (platform.iam, api); "platform.common.X" -> (platform.common, kernel). */
    static Ref refOf(String dotted) {
        String[] p = dotted.split("\\.");
        if (p[0].equals("platform")) {
            if (p[1].equals("common") || p[1].equals("security")) return new Ref("platform." + p[1], "kernel");
            return new Ref("platform." + p[1], p.length > 2 ? p[2] : "");
        }
        return new Ref(p[0], p.length > 1 ? p[1] : "");
    }

    static Map<String, String> sources() throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (Stream<Path> s = Files.walk(SRC)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                out.put(SRC.relativize(p).toString().replace(java.io.File.separatorChar, '.').replaceAll("\\.java$", ""), Files.readString(p));
            }
        }
        return out;
    }

    /** All violations for a set of sources keyed by dotted class name (relative to the root package). Pure, so it can be tested. */
    static List<String> violations(Map<String, String> sources) {
        List<String> v = new ArrayList<>();
        Map<String, Set<String>> deps = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            Ref self = refOf(e.getKey());
            Matcher m = IMPORT.matcher(e.getValue());
            while (m.find()) {
                Ref t = refOf(m.group(1).substring(ROOT.length()));
                if (t.module().equals("app")) { v.add(e.getKey() + " imports the app wiring package"); continue; }
                if (self.layer().equals("api") && t.layer().equals("internal")) v.add(e.getKey() + " (api) imports internal " + m.group(1));
                if (t.module().equals(self.module()) || t.layer().equals("kernel")) continue;
                if (self.module().equals("app")) continue;
                deps.computeIfAbsent(self.module(), k -> new LinkedHashSet<>()).add(t.module());
                if (!t.layer().equals("api")) v.add(e.getKey() + " imports " + m.group(1) + " (only <module>.api may be used across modules)");
            }
            String own = SCHEMA.get(self.module());
            if (own != null) {
                Matcher lit = LITERAL.matcher(e.getValue());
                while (lit.find()) {
                    String text = lit.group(1);
                    if (!SQL_WORD.matcher(text).find()) continue;
                    for (Map.Entry<String, String> sc : SCHEMA.entrySet()) {
                        if (sc.getValue().equals(own)) continue;
                        if (Pattern.compile("\\b" + sc.getValue() + "\\.[a-z_]+").matcher(text).find()) {
                            v.add(e.getKey() + " touches schema " + sc.getValue() + " in SQL: \"" + text + "\"");
                        }
                    }
                }
            }
        }
        // cycles
        for (String start : deps.keySet()) {
            if (reaches(deps, start, start, new LinkedHashSet<>())) v.add("module dependency cycle through " + start);
        }
        return v;
    }

    private static boolean reaches(Map<String, Set<String>> g, String from, String target, Set<String> seen) {
        for (String n : g.getOrDefault(from, Set.of())) {
            if (n.equals(target)) return true;
            if (seen.add(n) && reaches(g, n, target, seen)) return true;
        }
        return false;
    }

    @Test void theRealSourceTreeRespectsTheModuleRules() throws IOException {
        Map<String, String> src = sources();
        assertTrue(src.size() > 100, "expected to scan the whole code base, found " + src.size() + " files");
        assertEquals(List.of(), violations(src));
    }

    @Test void importingAnotherModulesInternalsIsCaught() {
        Map<String, String> bad = Map.of("platform.org.internal.X", "import com.alphaxine.alphavyne.platform.iam.internal.IamStore;\nclass X {}");
        assertEquals(1, violations(bad).size());
        assertTrue(violations(Map.of("fi.internal.web.C", "import com.alphaxine.alphavyne.platform.security.Principal;\nclass C {}")).isEmpty());
        assertEquals(1, violations(Map.of("fi.internal.web.C", "import com.alphaxine.alphavyne.platform.org.internal.OrgUnit;\nclass C {}")).size());
    }

    @Test void apiPackagesMayNotReachIntoInternals() {
        assertEquals(1, violations(Map.of("fi.api.Q", "import com.alphaxine.alphavyne.fi.internal.domain.Ledger;\nclass Q {}")).size());
    }

    @Test void theAppPackageCannotBeImported() {
        assertEquals(1, violations(Map.of("fi.internal.X", "import com.alphaxine.alphavyne.app.AppConfig;\nclass X {}")).size());
    }

    @Test void cyclesBetweenModulesAreCaught() {
        Map<String, String> cyc = Map.of(
                "platform.org.internal.A", "import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;\nclass A {}",
                "platform.masterdata.internal.B", "import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;\nclass B {}");
        assertTrue(violations(cyc).stream().anyMatch(s -> s.contains("cycle")));
    }

    @Test void sqlThatReachesIntoAnotherModulesSchemaIsCaught() {
        String bad = "package x;\nclass Q { static final String S = \"SELECT * FROM iam.app_user u JOIN org.plant p ON 1=1\"; }";
        assertEquals(1, violations(Map.of("platform.org.internal.Q", bad)).size());   // iam.* is foreign, org.* is its own
        String fine = "class Q { static final String S = \"SELECT * FROM org.plant p JOIN org.company_code c ON 1=1\"; static final String P = \"fi.journal.post\"; }";
        assertTrue(violations(Map.of("platform.org.internal.Q", fine)).isEmpty());
    }
}
