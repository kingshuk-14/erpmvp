package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.CatalogueFlows;
import com.alphaxine.alphavyne.mm.internal.service.ClassificationService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Material classification with any scheme and search by characteristic (MM-001); e-catalogue import, cart to requisition and punch-out through the adapter stub (MM-010). Over the real services, in memory. */
class MmClassificationCatalogueTest {
    static void cls(MmWave2Env e, String code, String scheme, String parent, String kind) {
        Map<String, Object> f = ErpEnv.m("name", code + " (test)", "scheme", scheme, "kindOfItem", kind);
        if (parent != null) f.put("parent", parent);
        e.refs.create("mm", MmMaterialsDocTypes.MATCLASS, new ReferenceService.Change(code, true, f), e.user);
    }

    static void chr(MmWave2Env e, String code, String cls, String type, String unit, String allowed, boolean required) {
        Map<String, Object> f = ErpEnv.m("name", code + " (test)", "class", cls, "dataType", type, "required", required);
        if (unit != null) f.put("unit", unit);
        if (allowed != null) f.put("allowedValues", allowed);
        e.refs.create("mm", MmMaterialsDocTypes.MATCHAR, new ReferenceService.Change(code, true, f), e.user);
    }

    static Doc classify(MmWave2Env e, String material, String cls, String... kv) {
        List<Map<String, Object>> lines = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < kv.length; i += 2) lines.add(ErpEnv.m("characteristic", kv[i], "value", kv[i + 1]));
        return e.create("mm", MmMaterialsDocTypes.MATCLASSIFY, ErpEnv.m("material", material, "class", cls), lines);
    }

    @Test void anySchemeOfClassesAndCharacteristicsClassifiesAndIsSearchableByCharacteristicIncludingSubclasses() {
        MmWave2Env e = MmWave2Env.inMemory();
        cls(e, "MRO", "INTERNAL", null, "MRO"); cls(e, "FASTENER", "INTERNAL", "MRO", "MRO"); cls(e, "SERV", "INTERNAL", null, "SERVICE"); cls(e, "UN_31", "UNSPSC", null, "MRO");
        chr(e, "MATERIAL_GRADE", "MRO", "LIST", null, "A2,A4,8.8", true); chr(e, "LENGTH_MM", "FASTENER", "NUMBER", "mm", null, true); chr(e, "SUPPLIER_NOTE", "FASTENER", "TEXT", null, null, false); chr(e, "RESPONSE_HOURS", "SERV", "NUMBER", "h", null, false);
        String bolt = e.material("Bolt", "EA"), bolt2 = e.material("Long bolt", "EA"), washer = e.material("Washer", "EA"), cleaning = e.material("Cleaning service", "EA");
        assertEquals(List.of("LENGTH_MM", "MATERIAL_GRADE", "SUPPLIER_NOTE"), ((List<?>) e.classification.characteristics("FASTENER")).stream().map(m -> ((Map<?, ?>) m).get("code")).toList(), "the subclass inherits the characteristics of its parent");
        Doc d = classify(e, bolt, "FASTENER", "MATERIAL_GRADE", "a2", "LENGTH_MM", "40.0", "SUPPLIER_NOTE", "Zinc plated");
        assertEquals("INTERNAL", Data.str(d.data(), "scheme"));
        assertEquals("a2".toUpperCase(), Data.str(Data.lines(d.data()).get(0), "value"), "a list value is stored as defined");
        assertEquals("40", Data.str(Data.lines(d.data()).get(1), "value"), "numbers are normalised");
        classify(e, bolt2, "FASTENER", "MATERIAL_GRADE", "A4", "LENGTH_MM", "120");
        classify(e, washer, "MRO", "MATERIAL_GRADE", "8.8");
        classify(e, cleaning, "SERV", "RESPONSE_HOURS", "4");
        // validations
        assertThrows(PlatformException.Invalid.class, () -> classify(e, e.material("X1", "EA"), "FASTENER", "MATERIAL_GRADE", "A2"), "a required characteristic is missing");
        assertThrows(PlatformException.Invalid.class, () -> classify(e, e.material("X2", "EA"), "FASTENER", "MATERIAL_GRADE", "ZZ", "LENGTH_MM", "5"), "value outside the list");
        assertThrows(PlatformException.Invalid.class, () -> classify(e, e.material("X3", "EA"), "FASTENER", "MATERIAL_GRADE", "A2", "LENGTH_MM", "long"), "not a number");
        assertThrows(PlatformException.Invalid.class, () -> classify(e, e.material("X4", "EA"), "MRO", "MATERIAL_GRADE", "A2", "LENGTH_MM", "5"), "a characteristic of a subclass does not apply to the parent");
        assertThrows(PlatformException.Conflict.class, () -> classify(e, bolt, "MRO", "MATERIAL_GRADE", "A2"), "one class per scheme");
        classify(e, bolt, "UN_31");  // a second scheme is fine
        assertThrows(PlatformException.Invalid.class, () -> classify(e, e.material("X5", "EA"), "NOPE"), "unknown class");
        // search
        List<Map<String, Object>> all = e.classification.search(new ClassificationService.Search(null, "MRO", null, null, null, null));
        assertEquals(3, all.size(), "MRO includes the FASTENER subclass: bolt, long bolt, washer");
        assertEquals(List.of(bolt, bolt2), e.classification.search(new ClassificationService.Search(null, "FASTENER", "LENGTH_MM", "GE", "40", null)).stream().map(m -> m.get("material")).toList());
        assertEquals(List.of(bolt2), e.classification.search(new ClassificationService.Search(null, null, "LENGTH_MM", "GT", "100", null)).stream().map(m -> m.get("material")).toList(), "numbers compare as numbers: 120 > 100 though '120' < '40' as text");
        assertEquals(3, e.classification.search(new ClassificationService.Search(null, "MRO", "MATERIAL_GRADE", "IN", "A2, a4,8.8", null)).size());
        assertEquals(List.of(bolt), e.classification.search(new ClassificationService.Search(null, null, "SUPPLIER_NOTE", "CONTAINS", "zinc", null)).stream().map(m -> m.get("material")).toList());
        assertEquals(List.of(cleaning), e.classification.search(new ClassificationService.Search("INTERNAL", "SERV", null, null, null, null)).stream().map(m -> m.get("material")).toList());
        assertEquals(1, e.classification.search(new ClassificationService.Search("UNSPSC", null, null, null, null, null)).size());
        assertThrows(PlatformException.Invalid.class, () -> e.classification.search(new ClassificationService.Search(null, null, "LENGTH_MM", "GT", "abc", null)));
        assertThrows(PlatformException.Invalid.class, () -> e.classification.search(new ClassificationService.Search(null, null, "LENGTH_MM", "BETWEEN", "1", null)));
        // a switched-off characteristic no longer applies; a required one that is switched off is not demanded
        e.refs.update("mm", MmMaterialsDocTypes.MATCHAR, "MATERIAL_GRADE", new ReferenceService.Change("MATERIAL_GRADE", false, null), e.user);
        classify(e, e.material("X6", "EA"), "FASTENER", "LENGTH_MM", "9");
    }

    static String csv(String... rows) { return String.join("\n", rows); }

    @Test void catalogueImportValidatesAllOrNothingThenActivatesSearchesAndBecomesARequisition() {
        MmWave2Env e = MmWave2Env.inMemory();
        String vendor = e.partner("VENDOR"), glove = e.material("Glove", "EA"), tape = e.material("Tape", "EA");
        String head = "sku,description,uom,unitPrice,material,leadTimeDays";
        CatalogueFlows.Import bad = new CatalogueFlows.Import(vendor, "MRO 2026", "INR", "2026-01-01", null, csv(head, "G-1,Glove pair,EA,12.50," + glove + ",3", "G-1,Dup,EA,1,,", "T-1,Tape,XX,abc,NOMAT,x"), true);
        Map<String, Object> dry = e.catalogue.importCsv(bad, e.user);
        @SuppressWarnings("unchecked") List<String> errs = (List<String>) dry.get("errors");
        assertTrue(errs.stream().anyMatch(x -> x.contains("appears twice")) && errs.stream().anyMatch(x -> x.contains("unit XX")) && errs.stream().anyMatch(x -> x.contains("not an amount")) && errs.stream().anyMatch(x -> x.contains("material NOMAT")), errs.toString());
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.importCsv(new CatalogueFlows.Import(vendor, "MRO 2026", "INR", "2026-01-01", null, bad.csv(), false), e.user), "nothing is saved when a row is wrong");
        assertTrue(e.catalogue.importCsv(new CatalogueFlows.Import(vendor, "x", "INR", null, null, "sku,description\nA,B", true), e.user).get("errors").toString().contains("column unitprice"), "a missing column is reported");
        String good = csv(head, "G-1,Glove pair,EA,12.50," + glove + ",3", "T-1,Masking tape,EA,40," + tape + ",", "P-9,Unmapped pen,EA,5,,");
        Map<String, Object> ok = e.catalogue.importCsv(new CatalogueFlows.Import(vendor, "MRO 2026", "INR", "2026-01-01", null, good, false), e.user);
        assertEquals(3, ok.get("accepted")); assertEquals(1L, ok.get("unmapped"));
        String cat = (String) ok.get("catalogue");
        assertEquals(0, e.catalogue.search("glove", null, e.user).size(), "a draft catalogue is not searchable");
        assertEquals("ACTIVE", e.act("mm", MmMaterialsDocTypes.CATALOG, cat, "activate", e.user).status());
        List<Map<String, Object>> hit = e.catalogue.search("glove", vendor, e.user);
        assertEquals(1, hit.size()); assertEquals(1250L, hit.get(0).get("unitPrice")); assertEquals(true, hit.get(0).get("orderable"));
        assertEquals(false, e.catalogue.search("pen", null, e.user).get(0).get("orderable"));
        // cart -> requisition
        Doc pr = e.catalogue.cartToRequisition(new CatalogueFlows.Cart("1000", "1010", "For the workshop", List.of(new CatalogueFlows.CartItem(cat, "G-1", new BigDecimal("20")), new CatalogueFlows.CartItem(cat, "T-1", new BigDecimal("3")))), e.user);
        assertEquals("DRAFT", pr.status()); assertEquals("INR", pr.currency());
        assertEquals(1250L, Data.lng(Data.lines(pr.data()).get(0), "estimatedPrice")); assertEquals(glove, Data.str(Data.lines(pr.data()).get(0), "material"));
        assertEquals(2, Data.lines(pr.data()).size());
        assertTrue(Data.str(pr.data(), "note").contains(cat));
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.cartToRequisition(new CatalogueFlows.Cart("1000", "1010", null, List.of(new CatalogueFlows.CartItem(cat, "P-9", BigDecimal.ONE))), e.user), "an unmapped item cannot be ordered");
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.cartToRequisition(new CatalogueFlows.Cart("1000", "1010", null, List.of(new CatalogueFlows.CartItem(cat, "NOPE", BigDecimal.ONE))), e.user));
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.cartToRequisition(new CatalogueFlows.Cart("1000", "1010", null, List.of()), e.user));
        // retired catalogues are not used
        e.act("mm", MmMaterialsDocTypes.CATALOG, cat, "retire", e.user);
        assertEquals(0, e.catalogue.search("glove", null, e.user).size());
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.cartToRequisition(new CatalogueFlows.Cart("1000", "1010", null, List.of(new CatalogueFlows.CartItem(cat, "G-1", BigDecimal.ONE))), e.user));
    }


    @Test void punchOutThroughTheAdapterStubReturnsACartThatBecomesARequisition() {
        MmWave2Env e = MmWave2Env.inMemory();
        String vendor = e.partner("VENDOR"), glove = e.material("Glove", "EA");
        e.refs.create("mm", MmMaterialsDocTypes.PUNCHOUT_VENDOR, new ReferenceService.Change("ACME", true, ErpEnv.m("name", "Acme shop (test)", "vendor", vendor, "endpoint", "https://shop.invalid/punchout", "buyerIdentity", "alphaxine-test")), e.user);
        Map<String, Object> ok = e.catalogue.importCsv(new CatalogueFlows.Import(vendor, "Acme", "INR", "2026-01-01", null, "sku,description,uom,unitPrice,material\nG-1,Glove,EA,10," + glove, false), e.user);
        e.act("mm", MmMaterialsDocTypes.CATALOG, (String) ok.get("catalogue"), "activate", e.user);
        Map<String, Object> s = e.catalogue.punchOutStart("ACME", "1000", "1010", e.user);
        assertTrue(s.get("url").toString().startsWith("stub://punchout/" + vendor + "/"), "the stub contacts nobody: " + s.get("url"));
        String no = (String) s.get("session");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("mm", MmMaterialsDocTypes.PUNCHOUT, no, "return", Map.of("payload", "G-1;1;1000;INR"), e.user), "the generic action cannot skip the cart conversion");
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.punchOutReturn(no, "G-1;one;1000;INR", e.user), "malformed cart");
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.punchOutReturn(no, "ZZ-9;1;1000;INR", e.user), "no material for the article number");
        Doc pr = e.catalogue.punchOutReturn(no, "G-1;4;1100;INR;EA\n", e.user);
        assertEquals("DRAFT", pr.status());
        assertEquals(1100L, Data.lng(Data.lines(pr.data()).get(0), "estimatedPrice"), "the price the supplier quoted at punch-out is used");
        Doc done = e.engine.get("mm", MmMaterialsDocTypes.PUNCHOUT, no, e.user);
        assertEquals("RETURNED", done.status()); assertEquals(pr.number(), Data.str(done.data(), "requisition"));
        assertThrows(PlatformException.Conflict.class, () -> e.catalogue.punchOutReturn(no, "G-1;1;1;INR", e.user), "a session returns once");
        e.p.config().values.put("mm.punchout.provider", "NO-SUCH");
        e.refs.update("mm", MmMaterialsDocTypes.PUNCHOUT_VENDOR, "ACME", new ReferenceService.Change("ACME", true, null), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.catalogue.punchOutStart("ACME", "1000", "1010", e.user), "an unknown provider is refused, never silently replaced");
    }
}
