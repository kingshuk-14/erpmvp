package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.plm.api.BomExtractionProvider;
import com.alphaxine.alphavyne.plm.api.GenerativeDesignProvider;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.service.BomExtractionFlows;
import com.alphaxine.alphavyne.plm.internal.service.BomExtractionService;
import com.alphaxine.alphavyne.plm.internal.service.PlmHooks;
import com.alphaxine.alphavyne.plm.internal.service.StubBomExtraction;
import com.alphaxine.alphavyne.plm.internal.service.StubGenerativeDesign;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLM-005 viewer formats and view manifest; PLM-009 BOM extraction from model structure and generative-design hooks behind the provider SPI (in-memory stores). */
class PlmModelTest {
    static final class Ext implements BomExtractionProvider, GenerativeDesignProvider {
        public String id() { return "ACME"; }
        public boolean external() { return true; }
        public List<Candidate> refine(String f, String n, List<Candidate> c) { return c; }
        public List<Suggestion> suggest(Brief b) { return List.of(); }
    }

    BomExtractionFlows flows;
    BomExtractionService extraction;
    final ErpEnv e = new ErpEnv(ErpEnv.inMemoryParts(new com.alphaxine.alphavyne.fi.FiEnv().company("1000", "INR", null, 2026))) {
        @Override protected void extendHooks(List<DocHook> hooks) {
            extraction = new BomExtractionService(plmDepth.documents, p.md(), p.config(), p.audit(), p.clock(), List.of(new StubBomExtraction(), new Ext()), List.of(new StubGenerativeDesign(), new Ext()));
            hooks.add(new PlmHooks.GenDesignHook(extraction)); hooks.add(new PlmHooks.BomExtractHook());
        }
    };

    Doc newDoc() { return e.create("plm", PlmDocTypes.DOCUMENT, ErpEnv.m("title", "Model (test)", "docClass", "MODEL"), List.of()); }

    Doc upload(Doc d, String file, byte[] bytes) { return e.engine.transition("plm", PlmDocTypes.DOCUMENT, d.number(), "add_revision", ErpEnv.m("fileName", file, "encoding", "BASE64", "content", Base64.getEncoder().encodeToString(bytes)), e.user); }

    Doc upload(Doc d, String file, String text) { return upload(d, file, text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }

    @SuppressWarnings("unchecked") static Map<String, Object> meta(Doc d, int i) { return (Map<String, Object>) ((List<Map<String, Object>>) d.data().get("revisions")).get(i).get("metadata"); }

    static final String STL = "solid tri\n facet normal 0 0 1\n  outer loop\n   vertex 0 0 0\n   vertex 10 0 0\n   vertex 0 5 2\n  endloop\n endfacet\nendsolid tri\n";

    static byte[] binaryStl(int triangles) {
        ByteBuffer b = ByteBuffer.allocate(84 + 50 * triangles).order(ByteOrder.LITTLE_ENDIAN);
        b.position(80); b.putInt(triangles);
        for (int t = 0; t < triangles; t++) { b.position(84 + 50 * t + 12); for (int v = 0; v < 9; v++) b.putFloat(v == 3 ? 4f : v); }
        return b.array();
    }

    @Test void meshAndImageFormatsAreCheckedAndShowTheirSizeAndTheViewManifestSaysWhatCanBeShown() {
        Doc d = upload(newDoc(), "part.stl", STL);
        assertEquals("STL", ((List<Map<String, Object>>) d.data().get("revisions")).get(0).get("format"));
        assertEquals(1L, meta(d, 0).get("triangles")); assertEquals("[10.0, 5.0, 2.0]", ((List<?>) meta(d, 0).get("size")).stream().map(x -> String.valueOf(((Number) x).doubleValue())).toList().toString());
        Map<String, Object> v = e.plmDepth.documents.view(d, null);
        assertEquals("MESH_3D", v.get("kind")); assertEquals(true, v.get("viewable"));
        Doc bin = upload(newDoc(), "part.stl", binaryStl(3));
        assertEquals(3L, meta(bin, 0).get("triangles")); assertEquals("binary", meta(bin, 0).get("encoding"));
        assertThrows(PlatformException.Invalid.class, () -> upload(newDoc(), "bad.stl", "solid x\nvertex 1 2\nendsolid"), "a vertex needs three coordinates");
        assertThrows(PlatformException.Invalid.class, () -> upload(newDoc(), "bad2.stl", STL.replace("endsolid tri", "")), "truncated ASCII STL");
        Doc obj = upload(newDoc(), "part.obj", "o Plate\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\no Bolt\nv 2 2 2\nf 1 2 4\n");
        assertEquals(4L, meta(obj, 0).get("vertices")); assertEquals(2L, meta(obj, 0).get("objects"));
        String gltf = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"name\":\"Root\",\"children\":[1,2]},{\"name\":\"A\",\"mesh\":0},{\"name\":\"B\",\"mesh\":0}],\"meshes\":[{\"primitives\":[]}]}";
        Doc g = upload(newDoc(), "asm.gltf", gltf);
        assertEquals(3L, meta(g, 0).get("nodes")); assertEquals(1L, meta(g, 0).get("meshes"));
        assertThrows(PlatformException.Invalid.class, () -> upload(newDoc(), "old.gltf", gltf.replace("2.0", "1.0")), "only glTF 2");
        byte[] png = new byte[33]; png[0] = (byte) 0x89; png[1] = 'P'; png[2] = 'N'; png[3] = 'G'; ByteBuffer.wrap(png).order(ByteOrder.BIG_ENDIAN).putInt(16, 640).putInt(20, 480);
        Doc img = upload(newDoc(), "photo.png", png);
        assertEquals(640L, meta(img, 0).get("width")); assertEquals("IMAGE", e.plmDepth.documents.view(img, "A").get("kind"));
        assertThrows(PlatformException.Invalid.class, () -> upload(newDoc(), "fake.png", "not a png at all"));
        Doc svg = upload(newDoc(), "sketch.svg", "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>");
        Map<String, Object> sv = e.plmDepth.documents.view(svg, "A");
        assertEquals("NONE", sv.get("kind")); assertTrue(String.valueOf(sv.get("reason")).contains("scripts"), "active SVG content is never displayed");
        Doc dxf = upload(newDoc(), "plan.dxf", CadSamples.dxf(3, "OUTLINE"));
        assertEquals("DRAWING_2D", e.plmDepth.documents.view(dxf, "A").get("kind"));
        Doc step = upload(newDoc(), "p.stp", CadSamples.step("P1", 2));
        Map<String, Object> st = e.plmDepth.documents.view(step, "A");
        assertEquals("NONE", st.get("kind")); assertTrue(String.valueOf(st.get("reason")).contains("A-80"), "STEP needs a converter and the reason says so");
        assertEquals("PDF", e.plmDepth.documents.view(upload(newDoc(), "s.pdf", "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n"), "A").get("kind"));
    }

    static String step(Map<String, String[]> products, String... usages) {
        StringBuilder sb = new StringBuilder("ISO-10303-21;\nHEADER;\nFILE_DESCRIPTION(('t'),'2;1');\nFILE_NAME('a.stp','2026-11-25T10:00:00',('A'),('O'),'p','s','');\nFILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));\nENDSEC;\nDATA;\n#1=APPLICATION_CONTEXT('x');\n");
        int id = 10;
        List<String> pd = new ArrayList<>();
        for (String[] p : products.values()) {
            sb.append('#').append(id).append("=PRODUCT('").append(p[0]).append("','").append(p[1]).append("','',(#1));\n#").append(id + 1).append("=PRODUCT_DEFINITION_FORMATION('','',#").append(id).append(");\n#").append(id + 2).append("=PRODUCT_DEFINITION('design','',#").append(id + 1).append(",#1);\n");
            pd.add(p[0] + "=#" + (id + 2));
            id += 3;
        }
        int n = 100;
        for (String u : usages) {
            String[] x = u.split(">");
            String parent = pd.stream().filter(s -> s.startsWith(x[0] + "=")).findFirst().orElseThrow().split("=")[1], child = pd.stream().filter(s -> s.startsWith(x[1] + "=")).findFirst().orElseThrow().split("=")[1];
            sb.append('#').append(n++).append("=NEXT_ASSEMBLY_USAGE_OCCURRENCE('").append(n).append("','occ','',").append(parent).append(',').append(child).append(",$);\n");
        }
        return sb.append("ENDSEC;\nEND-ISO-10303-21;\n").toString();
    }

    Map<String, String[]> parts(String asm, String plate, String bolt) {
        Map<String, String[]> m = new java.util.LinkedHashMap<>();
        m.put("asm", new String[] {asm, "Pump assembly"}); m.put("plate", new String[] {plate, "Base plate"}); m.put("bolt", new String[] {bolt, "Bolt M6"});
        return m;
    }

    Doc extract(Doc model, String product) { return flows().extract(model.number(), null, product, "1010", e.user); }

    BomExtractionFlows flows() { if (flows == null) flows = new BomExtractionFlows(e.engine, extraction, e.p.md(), e.p.clock()); return flows; }

    @SuppressWarnings("unchecked") static List<Map<String, Object>> lines(Doc d) { return (List<Map<String, Object>>) d.data().get("lines"); }

    @Test void aStepStructureBecomesReviewedBomCandidatesAndThenADraftEbom() {
        String fg = e.material("Pump", "EA"), plate = e.material("Base plate", "EA"), bolt = e.material("Bolt M6", "EA");
        // the model uses the material numbers as part numbers for the plate; the bolt has a CAD number that is not in the master
        Doc model = upload(newDoc(), "pump.stp", step(parts("PUMP-ASM", plate, "BOLT-M6"), "PUMP-ASM>" + plate, "PUMP-ASM>BOLT-M6", "PUMP-ASM>BOLT-M6", "PUMP-ASM>BOLT-M6"));
        Doc x = extract(model, fg);
        assertEquals("DRAFT", x.status());
        List<Map<String, Object>> ls = lines(x);
        assertEquals(3, ls.size(), "assembly, plate and one bolt line with the repeats merged into a quantity");
        Map<String, Object> bl = ls.stream().filter(l -> "BOLT-M6".equals(l.get("partNumber"))).findFirst().orElseThrow();
        assertEquals(3L, ((Number) bl.get("qty")).longValue()); assertEquals(1L, ((Number) bl.get("level")).longValue()); assertEquals("PUMP-ASM", bl.get("parent"));
        assertFalse(bl.containsKey("material") && bl.get("material") != null, "not in the master: nothing is guessed");
        Map<String, Object> pl = ls.stream().filter(l -> plate.equals(l.get("partNumber"))).findFirst().orElseThrow();
        assertEquals(plate, pl.get("material"), "an identifier that is a material number is matched");
        assertEquals("STUB", x.data().get("provider"));
        // creating the BOM before the bolt is mapped is refused and names it
        PlatformException.Invalid err = assertThrows(PlatformException.Invalid.class, () -> flows().createBom(x.number(), e.user));
        assertTrue(err.getMessage().contains("BOLT-M6"), err.getMessage());
        // the reviewer maps the bolt (edit the draft extraction) and corrects nothing else
        List<Map<String, Object>> edited = new ArrayList<>();
        for (Map<String, Object> l : ls) { Map<String, Object> c = new java.util.LinkedHashMap<>(l); if ("BOLT-M6".equals(c.get("partNumber"))) c.put("material", bolt); edited.add(c); }
        e.engine.update("plm", PlmDocTypes.BOMXTRACT, x.number(), x.data(), edited, x.version(), e.user);
        Doc done = flows().createBom(x.number(), e.user);
        assertEquals("CONFIRMED", done.status());
        Doc bom = e.engine.get("plm", PlmDocTypes.BOM, Data.str(done.data(), "bom"), e.user);
        assertEquals("DRAFT", bom.status()); assertEquals("EBOM", bom.data().get("bomType")); assertEquals(fg, bom.data().get("material"));
        assertEquals(2, Data.lines(bom.data()).size());
        assertEquals(3L, Data.lines(bom.data()).stream().filter(l -> bolt.equals(l.get("component"))).mapToLong(l -> ((Number) l.get("qty")).longValue()).sum(), "quantity 3 from the three occurrences");
        assertThrows(PlatformException.class, () -> flows().createBom(x.number(), e.user), "an extraction creates one BOM");
    }

    @Test void glTfObjAndUnreadableFormatsAndTheProviderSwitches() {
        String fg = e.material("Frame", "EA");
        String gltf = "{\"asset\":{\"version\":\"2.0\"},\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"name\":\"Frame\",\"children\":[1,2,3]},{\"name\":\"Rail.001\",\"mesh\":0},{\"name\":\"Rail.002\",\"mesh\":0},{\"name\":\"Body1\",\"extras\":{\"partNumber\":\"cap-77\"},\"mesh\":0}],\"meshes\":[{}]}";
        Doc x = extract(upload(newDoc(), "frame.gltf", gltf), fg);
        Map<String, Object> rail = lines(x).stream().filter(l -> "Rail".equals(l.get("partNumber"))).findFirst().orElseThrow();
        assertEquals(2L, ((Number) rail.get("qty")).longValue(), "Rail.001 and Rail.002 are two instances of one part");
        assertTrue(lines(x).stream().anyMatch(l -> "cap-77".equals(l.get("partNumber"))), "extras.partNumber is used as written by the exporter");
        Map<String, Object> low = lines(x).stream().filter(l -> "cap-77".equals(l.get("partNumber"))).findFirst().orElseThrow();
        assertTrue(String.valueOf(low.get("note")).contains("not look like a part number"), "the stub doubts a lower-case identifier");
        Doc o = extract(upload(newDoc(), "flat.obj", "o BRACKET\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\no BRACKET.1\nf 1 2 3\ng WASHER\nf 1 2 3\n"), fg);
        assertEquals(3, lines(o).size(), "assembly placeholder plus two parts (the repeated bracket merged)");
        assertTrue(String.valueOf(o.data().get("notes")).contains("flat"));
        assertThrows(PlatformException.Invalid.class, () -> extract(upload(newDoc(), "p.igs", CadSamples.iges("P", 2)), fg), "IGES has no readable structure here");
        assertThrows(PlatformException.Invalid.class, () -> extract(upload(newDoc(), "p.sldprt", "native bytes"), fg), "native CAD needs a converter");
        // provider switches: NONE reads only; an unknown provider and an external one are refused
        e.p.config().values.put("plm.ai.provider", "NONE");
        assertEquals("NONE", extract(upload(newDoc(), "f2.gltf", gltf), fg).data().get("provider"));
        e.p.config().values.put("plm.ai.provider", "ACME");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> extract(upload(newDoc(), "f3.gltf", gltf), fg)).getMessage().contains("outside the network"), "external providers are default-deny");
        e.p.config().values.put("plm.ai.allow_external", true);
        assertEquals("ACME", extract(upload(newDoc(), "f4.gltf", gltf), fg).data().get("provider"));
        e.p.config().values.put("plm.ai.provider", "NOPE");
        assertThrows(PlatformException.Invalid.class, () -> extract(upload(newDoc(), "f5.gltf", gltf), fg));
    }

    @Test void generativeDesignSuggestionsAreProposalsADecisionIsNeededForEachAndTheStubSaysItComputedNothing() {
        Doc g = e.create("plm", PlmDocTypes.GENDESIGN, ErpEnv.m("title", "Lighter bracket (test)", "objective", "MASS_REDUCTION", "designSpace", "80x40x25 mm envelope, bolt holes fixed", "loadCases", "200 N pull", "constraints", "CNC 3-axis, min wall 2 mm", "massTargetPct", 35), List.of());
        e.act("plm", PlmDocTypes.GENDESIGN, g.number(), "generate", e.user);
        Doc r = e.engine.get("plm", PlmDocTypes.GENDESIGN, g.number(), e.user);
        assertEquals("GENERATED", r.status()); assertEquals("STUB", r.data().get("provider"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> ss = (List<Map<String, Object>>) r.data().get("suggestions");
        assertTrue(ss.size() >= 4, "topology, pockets, lattice (target 35 percent) and the constraint check");
        assertTrue(ss.stream().allMatch(s -> "".equals(s.get("estimatedMassChangePct")) && String.valueOf(s.get("caveat")).contains("nothing was computed")), "no invented figures");
        assertThrows(PlatformException.Invalid.class, () -> e.act("plm", PlmDocTypes.GENDESIGN, g.number(), "close", e.user), "undecided suggestions block closing");
        for (Map<String, Object> s : ss) e.engine.transition("plm", PlmDocTypes.GENDESIGN, g.number(), "decide", ErpEnv.m("suggestion", s.get("no"), "decision", s.get("no").equals(1L) ? "ACCEPT" : "REJECT", "comment", "reviewed"), e.user);
        assertThrows(PlatformException.class, () -> e.engine.transition("plm", PlmDocTypes.GENDESIGN, g.number(), "decide", ErpEnv.m("suggestion", 1, "decision", "REJECT"), e.user), "decided once");
        e.act("plm", PlmDocTypes.GENDESIGN, g.number(), "close", e.user);
        @SuppressWarnings("unchecked") List<Map<String, Object>> after = (List<Map<String, Object>>) e.engine.get("plm", PlmDocTypes.GENDESIGN, g.number(), e.user).data().get("suggestions");
        assertEquals("ACCEPTED", after.get(0).get("status")); assertEquals("REJECTED", after.get(1).get("status"));
        Doc g2 = e.create("plm", PlmDocTypes.GENDESIGN, ErpEnv.m("title", "External (test)", "objective", "COST", "designSpace", "x"), List.of());
        e.p.config().values.put("plm.ai.provider", "ACME");
        assertThrows(PlatformException.Invalid.class, () -> e.act("plm", PlmDocTypes.GENDESIGN, g2.number(), "generate", e.user), "default-deny for providers that send data out");
    }
}
