package com.alphaxine.alphavyne.erp;

import java.util.ArrayList;
import java.util.List;

/** Small hand-made exchange-format samples for the vault tests. They are synthetic files (not exported from any CAD system). */
final class CadSamples {
    private CadSamples() {}

    static String step(String productId, int extraEntities) {
        StringBuilder sb = new StringBuilder("ISO-10303-21;\nHEADER;\nFILE_DESCRIPTION(('Synthetic test part'),'2;1');\nFILE_NAME('" + productId + ".stp','2026-11-25T10:00:00',('Test Author'),('Alphaxine Demo'),'Preproc 1.0','TestCAD 9','');\n"
                + "FILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));\nENDSEC;\nDATA;\n#1=PRODUCT('" + productId + "','Bracket','',(#2));\n#2=PRODUCT_CONTEXT('',#3,'mechanical');\n#3=APPLICATION_CONTEXT('x');\n");
        for (int i = 0; i < extraEntities; i++) sb.append("#").append(10 + i).append("=CARTESIAN_POINT('',(").append(i).append(".,0.,0.));\n");
        return sb.append("ENDSEC;\nEND-ISO-10303-21;\n").toString();
    }

    static String dxf(int lines, String layer) {
        StringBuilder sb = new StringBuilder("0\nSECTION\n2\nHEADER\n9\n$ACADVER\n1\nAC1027\n9\n$INSUNITS\n70\n4\n0\nENDSEC\n0\nSECTION\n2\nTABLES\n0\nTABLE\n2\nLAYER\n0\nLAYER\n2\n" + layer + "\n70\n0\n0\nENDTAB\n0\nENDSEC\n0\nSECTION\n2\nENTITIES\n");
        for (int i = 0; i < lines; i++) sb.append("0\nLINE\n8\n").append(layer).append("\n10\n").append(i).append(".0\n20\n0.0\n11\n").append(i + 1).append(".0\n21\n5.0\n");
        sb.append("0\nCIRCLE\n8\n").append(layer).append("\n10\n5.0\n20\n5.0\n40\n2.0\n0\nENDSEC\n0\nEOF\n");
        return sb.toString();
    }

    static String pdf(String title, int pages) {
        StringBuilder sb = new StringBuilder("%PDF-1.7\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Count " + pages + ">>endobj\n");
        for (int i = 0; i < pages; i++) sb.append(3 + i).append(" 0 obj<</Type/Page/Parent 2 0 R>>endobj\n");
        return sb.append("9 0 obj<</Title(").append(title).append(")/Producer(TestWriter)>>endobj\ntrailer<<>>\n%%EOF\n").toString();
    }

    private static String rec(String body, char sec, int n) { return String.format("%-72s%c%7d\n", body, sec, n); }

    private static String h(String v) { return v.length() + "H" + v; }

    /** A tiny IGES file with a Start, Global, Directory (2 lines per entity), Parameter and Terminate section. */
    static String iges(String productId, int entities) {
        List<String> out = new ArrayList<>();
        out.add(rec("Synthetic IGES test file", 'S', 1));
        String glob = "1H,,1H;," + h(productId) + "," + h(productId + ".igs") + "," + h("TestCD") + "," + h("Preproc1") + ",32,38,6,308,15," + h(productId) + ",1.0,2," + h("MM") + ",1,0.01," + h("20261125.100000")
                + ",1E-06,100.0," + h("Test Author") + "," + h("Alphaxine Demo") + ",11,0;";
        int g = 0;
        for (int i = 0; i < glob.length(); i += 72) out.add(rec(glob.substring(i, Math.min(glob.length(), i + 72)), 'G', ++g));
        int d = 0, p = 0;
        List<String> dl = new ArrayList<>(), pl = new ArrayList<>();
        for (int i = 0; i < entities; i++) {
            dl.add(rec(String.format("%8d%8d%8d%8d%8d%8d%8d%8d%8s", 110, i + 1, 0, 0, 0, 0, 0, 0, "00000000"), 'D', ++d));
            dl.add(rec(String.format("%8d%8d%8d%8d%8d%8s%8s%8s%8d", 110, 0, 0, 1, 0, "", "", "", 0), 'D', ++d));
            pl.add(rec("110,0.,0.,0.," + i + ".,0.,0.;", 'P', ++p));
        }
        out.addAll(dl); out.addAll(pl);
        out.add(String.format("S%7dG%7dD%7dP%7d%40s%c%7d\n", 1, g, d, p, "", 'T', 1));
        return String.join("", out);
    }
}
