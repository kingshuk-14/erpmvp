package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** PLM-001 further exchange formats: 3MF, IFC, JT, Parasolid, ACIS SAT. The samples are authored here, not exported from any CAD system. */
class PlmCloseTest {
    final ErpEnv e = ErpEnv.inMemory();

    Doc rev(String file, byte[] bytes) {
        Doc d = e.create("plm", PlmDocTypes.DOCUMENT, ErpEnv.m("title", "Sample " + file, "docClass", "MODEL"), List.of());
        return e.engine.transition("plm", PlmDocTypes.DOCUMENT, d.number(), "add_revision", ErpEnv.m("fileName", file, "encoding", "BASE64", "content", Base64.getEncoder().encodeToString(bytes)), e.user);
    }

    @SuppressWarnings("unchecked") Map<String, Object> meta(Doc d) { return (Map<String, Object>) ((List<Map<String, Object>>) d.data().get("revisions")).get(0).get("metadata"); }

    static byte[] zip(String name, String body) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(o)) { z.putNextEntry(new ZipEntry(name)); z.write(body.getBytes(StandardCharsets.UTF_8)); z.closeEntry(); }
        return o.toByteArray();
    }

    static final String MODEL = "<?xml version=\"1.0\"?><model unit=\"millimeter\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\"><metadata name=\"Title\">Bracket</metadata>"
            + "<resources><object id=\"1\" type=\"model\"><mesh><vertices><vertex x=\"0\" y=\"0\" z=\"0\"/><vertex x=\"1\" y=\"0\" z=\"0\"/><vertex x=\"0\" y=\"1\" z=\"0\"/><vertex x=\"0\" y=\"0\" z=\"1\"/></vertices>"
            + "<triangles><triangle v1=\"0\" v2=\"1\" v3=\"2\"/><triangle v1=\"0\" v2=\"1\" v3=\"3\"/></triangles></mesh></object></resources><build><item objectid=\"1\"/></build></model>";

    @Test void threeMfIsReadAndHostileArchivesAreRefused() throws Exception {
        Map<String, Object> m = meta(rev("bracket.3mf", zip("3D/3dmodel.model", MODEL)));
        assertEquals("millimeter", m.get("unit"));
        assertEquals(1L, m.get("objectCount"));
        assertEquals(4L, m.get("vertexCount"));
        assertEquals(2L, m.get("triangleCount"));
        assertEquals("Bracket", m.get("title"));
        assertThrows(PlatformException.Invalid.class, () -> rev("x.3mf", "not a zip".getBytes()));
        assertThrows(PlatformException.Invalid.class, () -> rev("x.3mf", zip("other.xml", "<a/>")), "model part missing");
        assertThrows(PlatformException.Invalid.class, () -> rev("x.3mf", zip("3D/3dmodel.model", "<!DOCTYPE m [<!ENTITY a \"b\">]>" + MODEL)), "a DOCTYPE is refused");
        assertThrows(PlatformException.Invalid.class, () -> rev("x.3mf", zip("3D/3dmodel.model", "<model>" + "A".repeat(9 * 1024 * 1024) + "</model>")), "decompression bomb guard");
    }

    @Test void ifcJtParasolidAndSatHeadersAreChecked() {
        String ifc = "ISO-10303-21;\nHEADER;\nFILE_SCHEMA(('IFC4'));\nENDSEC;\nDATA;\n#1=IFCPROJECT('0YvctVUKr0kugbFTf53O9L',$,'Plant hall',$,$,$,$,$,$);\n#2=IFCWALL('1',$,'W1',$,$,$,$,$,$);\n#3=IFCSLAB('2',$,'S1',$,$,$,$,$,$);\nENDSEC;\nEND-ISO-10303-21;\n";
        Map<String, Object> i = meta(rev("hall.ifc", ifc.getBytes(StandardCharsets.ISO_8859_1)));
        assertEquals("IFC4", i.get("schema"));
        assertEquals(3L, i.get("entityCount"));
        assertEquals("Plant hall", i.get("projectName"));
        assertEquals(2L, i.get("buildingElements"));
        assertThrows(PlatformException.Invalid.class, () -> rev("x.ifc", ifc.replace("IFC4", "AUTOMOTIVE").getBytes()));
        byte[] jt = ("Version 9.5 JT" + " ".repeat(66) + "rest").getBytes(StandardCharsets.ISO_8859_1);
        assertEquals("9.5", meta(rev("asm.jt", jt)).get("version"));
        assertThrows(PlatformException.Invalid.class, () -> rev("x.jt", "garbage".getBytes()));
        String xt = "**ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz**************************\n**PART1;\nMC=generic;SCH_1200000_12006;\n**PART2;\n";
        Map<String, Object> p = meta(rev("part.x_t", xt.getBytes()));
        assertEquals("SCH_1200000_12006", p.get("schema"));
        assertEquals(2L, p.get("partitions"));
        assertThrows(PlatformException.Invalid.class, () -> rev("x.x_t", "hello".getBytes()));
        String sat = "700 0 1 0\n9 Alphaxine 8 Test 6 ACIS\n-0 body $-1 -1 $-1 $1 $-1 #\n";
        Map<String, Object> s = meta(rev("part.sat", sat.getBytes()));
        assertTrue(Math.abs(((Number) s.get("acisVersion")).doubleValue() - 7.0) < 1e-9);
        assertEquals(1L, s.get("bodies"));
        assertThrows(PlatformException.Invalid.class, () -> rev("x.sat", "hello\nworld\nagain\n".getBytes()));
    }

    @Test void viewManifestSaysWhyNewFormatsAreNotShown() throws Exception {
        Doc d = rev("bracket.3mf", zip("3D/3dmodel.model", MODEL));
        Map<String, Object> v = e.plmDepth.documents.view(d, "A");
        assertFalse((boolean) v.get("viewable"));
        assertTrue(String.valueOf(v.get("reason")).contains("3MF"));
        assertTrue(e.plmDepth.documents.formats().get("formats").toString().contains("IFC"));
    }
}
