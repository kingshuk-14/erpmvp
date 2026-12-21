package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.sd.api.PortalFieldMatrix;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-13: the field exposure matrix is committed as a fixture and the projection is deny-by-default. */
class PortalFieldMatrixTest {
    static final String[] SECRETS = {"costValue", "margin", "creditLimit", "creditExposure", "internalNote", "listUnitPrice", "pricing", "atpSource", "valuationClass", "attachments", "futureFieldAddedLater"};

    @Test void theFixtureEqualsTheMatrixInCode() throws Exception {
        List<String> fixture = new ArrayList<>();
        for (String l : Files.readAllLines(Path.of("src/test/resources/portal/field-matrix.csv"))) if (!l.isBlank() && !l.startsWith("#")) fixture.add(l.trim());
        assertEquals(fixture, PortalFieldMatrix.rows(), "changing what a customer may see needs a change to the fixture (security review)");
    }

    @Test void noMatrixFieldNamesAnInternalConcept() {
        for (String r : PortalFieldMatrix.rows()) {
            String f = r.split(",")[1].toLowerCase();
            for (String bad : new String[] {"cost", "margin", "credit", "internal", "attach", "pricing", "valuation"}) assertFalse(f.contains(bad), r);
        }
    }

    private static Map<String, Object> withSecrets(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<>(m);
        for (String s : SECRETS) out.put(s, "LEAK-" + s);
        return out;
    }

    @Test void aFieldAddedLaterNeverLeaksInAnyKind() {
        for (String kind : List.of("ME", "ORDER", "ORDER_DETAIL", "ORDER_LINE", "DELIVERY", "DELIVERY_LINE", "INVOICE", "BALANCE", "ACCOUNT", "TICKET", "TICKET_DETAIL", "TICKET_MESSAGE")) {
            Map<String, Object> src = withSecrets(Map.of("number", "N1"));
            for (String row : PortalFieldMatrix.rows()) {
                String[] c = row.split(",", -1);
                if (c[0].equals(kind) && c[2].isEmpty()) src.put(c[1], "v");
            }
            String json = PortalFieldMatrix.project(kind, src).toString();
            for (String s : SECRETS) assertFalse(json.contains(s), kind + " leaked " + s);
        }
    }

    @Test void nestedStructureIsProjectedAgainAndAScalarCannotCarryStructure() {
        Map<String, Object> line = withSecrets(Map.of("lineNo", 1L, "material", "M"));
        Map<String, Object> order = withSecrets(Map.of("number", "O1", "lines", List.of(line), "status", Map.of("hidden", "x"), "amount", List.of(1)));
        Map<String, Object> out = PortalFieldMatrix.project("ORDER_DETAIL", order);
        assertEquals(List.of(Map.of("lineNo", 1L, "material", "M")), out.get("lines"));
        assertFalse(out.containsKey("status"), "a map where a scalar is expected is dropped");
        assertFalse(out.containsKey("amount"));
        assertFalse(out.toString().contains("LEAK"));
    }

    @Test void anUnknownKindFailsClosed() {
        assertThrows(IllegalArgumentException.class, () -> PortalFieldMatrix.project("INTERNAL_NOTE", Map.of("a", 1)));
        assertTrue(PortalFieldMatrix.allowed("INVOICE", "number"));
        assertFalse(PortalFieldMatrix.allowed("INVOICE", "costValue"));
    }
}
