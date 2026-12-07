package com.alphaxine.alphavyne.platform.masterdata.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.util.List;
import org.junit.jupiter.api.Test;

class MasterDataServiceTest {
    private final TestEnv env = new TestEnv();
    private final MasterDataService md = env.masterData;

    private MasterDataService.PartnerRequest bp(String name, String... roles) {
        return new MasterDataService.PartnerRequest("ORGANISATION", name, "TAX1", "IN", "a@b.example", null, "Kolkata", null, List.of(roles), null, null);
    }

    @Test void partnersGetNumbersFromTheConfiguredRange() {
        BusinessPartner a = md.createPartner(bp("Acme Traders", "CUSTOMER"), "u");
        BusinessPartner b = md.createPartner(bp("Globex", "VENDOR", "CUSTOMER"), "u");
        assertEquals("BP00000001", a.number());
        assertEquals("BP00000002", b.number());
        assertEquals(1, env.audit.events.stream().filter(e -> e.action().equals("BP_CREATED") && e.objectId().equals("BP00000001")).count());
        assertTrue(md.businessPartnerExists("BP00000001"));
        assertFalse(md.businessPartnerExists("BP99999999"));
    }

    @Test void creationValidatesAllFields() {
        PlatformException e = assertThrows(PlatformException.Invalid.class, () -> md.createPartner(
                new MasterDataService.PartnerRequest("ALIEN", " ", null, "india", "nope", null, null, null, List.of("KING"), null, null), "u"));
        assertTrue(e.errors().size() >= 5, e.errors().toString());
        assertThrows(PlatformException.Invalid.class, () -> md.createPartner(bp("No roles"), "u"));
    }

    @Test void numberRangeProblemsSurfaceAsErrorsAndNothingIsStored() {
        env.numberStore.update(new com.alphaxine.alphavyne.platform.numbering.internal.NumberRange(
                env.numberStore.list().get(0).id(), "BUSINESS_PARTNER", "*", 0, "BP", 8, 1, 99999999, false, "off", 0));
        assertThrows(PlatformException.Invalid.class, () -> md.createPartner(bp("X", "CUSTOMER"), "u"));
        assertTrue(md.partners(null, null, null).isEmpty());
    }

    @Test void updateKeepsKindAndNumberAndUsesOptimisticLocking() {
        BusinessPartner a = md.createPartner(bp("Acme", "CUSTOMER"), "u");
        BusinessPartner u = md.updatePartner(a.number(), new MasterDataService.PartnerRequest("PERSON", "Acme Ltd", null, "IN", null, null, null, null, List.of("CUSTOMER", "VENDOR"), null, 0), "v");
        assertEquals("ORGANISATION", u.kind());               // kind is immutable
        assertEquals("Acme Ltd", u.name());
        assertEquals(1, u.version());
        assertEquals("u", u.createdBy());
        assertEquals("v", u.updatedBy());
        assertThrows(PlatformException.Conflict.class, () -> md.updatePartner(a.number(), new MasterDataService.PartnerRequest("ORGANISATION", "Stale", null, null, null, null, null, null, List.of("CUSTOMER"), null, 0), "w"));
        assertThrows(PlatformException.NotFound.class, () -> md.updatePartner("BP404", bp("x", "CUSTOMER"), "w"));
    }

    @Test void deactivatedPartnersDropOutOfTheDirectory() {
        BusinessPartner a = md.createPartner(bp("Acme", "CUSTOMER"), "u");
        md.updatePartner(a.number(), new MasterDataService.PartnerRequest(null, "Acme", null, null, null, null, null, null, List.of("CUSTOMER"), false, 0), "u");
        assertFalse(md.businessPartnerExists(a.number()));
    }

    @Test void searchMatchesNameOrNumberAndRole() {
        md.createPartner(bp("Acme Traders", "CUSTOMER"), "u");
        md.createPartner(bp("Globex Supplies", "VENDOR"), "u");
        assertEquals(1, md.search("acme", null, 10).size());
        assertEquals("Globex Supplies", md.search(null, "VENDOR", 10).get(0).name());
        assertEquals("Acme Traders", md.search("bp00000001", null, 10).get(0).name());
        assertEquals(2, md.search("", null, 10).size());
        assertEquals(1, md.search("", null, 1).size());
    }

    @Test void materialsNeedAnExistingUnitAndAType() {
        assertEquals("MAT00000001", md.createMaterial(new MasterDataService.MaterialRequest("Steel plate", "RAW", "KG", null, null), "u").number());
        assertThrows(PlatformException.Invalid.class, () -> md.createMaterial(new MasterDataService.MaterialRequest("x", "RAW", "NOPE", null, null), "u"));
        assertThrows(PlatformException.Invalid.class, () -> md.createMaterial(new MasterDataService.MaterialRequest("x", "WIDGET", "KG", null, null), "u"));
        assertTrue(md.materialExists("MAT00000001"));
    }

    @Test void currenciesAndUnits() {
        assertTrue(md.currencyExists("INR"));
        assertEquals(2, md.currencyMinorUnits("INR").orElseThrow());
        assertEquals(0, md.currencyMinorUnits("JPY").orElseThrow());
        assertFalse(md.currencyExists("XXX"));
        md.createCurrency("NOK", "Norwegian krone", 2, "u");
        assertThrows(PlatformException.Conflict.class, () -> md.createCurrency("NOK", "again", 2, "u"));
        assertThrows(PlatformException.Invalid.class, () -> md.createCurrency("no", "bad", 9, "u"));
        md.createUom("BOX", "Box", "COUNT", "u");
        assertTrue(md.uomExists("BOX"));
        assertThrows(PlatformException.Invalid.class, () -> md.createUom("b o x", "x", "WEIRD", "u"));
    }

    // ---- exchange rates (FI-002) ----------------------------------------------------------------------------------

    private MasterDataService.RateRequest rr(String from, String to, String date, String rate) {
        return new MasterDataService.RateRequest(from, to, null, java.time.LocalDate.parse(date), new java.math.BigDecimal(rate));
    }

    @Test void ratesAreHistoryTheLatestOnOrBeforeTheDateWinsAndInversesAreDerived() {
        md.createRate(rr("USD", "INR", "2026-04-01", "80"), "u");
        md.createRate(rr("USD", "INR", "2026-06-01", "83.5"), "u");
        java.time.LocalDate d = java.time.LocalDate.parse("2026-05-31");
        assertEquals(new java.math.BigDecimal("80.0000000000"), md.rate("USD", "INR", "M", d).orElseThrow());
        assertEquals(new java.math.BigDecimal("83.5000000000"), md.rate("USD", "INR", "M", java.time.LocalDate.parse("2026-06-01")).orElseThrow());
        assertTrue(md.rate("USD", "INR", "M", java.time.LocalDate.parse("2026-03-31")).isEmpty());
        assertEquals(java.math.BigDecimal.ONE, md.rate("USD", "USD", "M", d).orElseThrow());
        assertEquals(new java.math.BigDecimal("0.012500000000"), md.rate("INR", "USD", "M", d).orElseThrow());   // 1/80, 12 decimals
        assertTrue(md.rate("USD", "EUR", "M", d).isEmpty());
        assertTrue(md.rate("USD", "INR", "B", d).isEmpty(), "another rate type is a separate table");
    }

    @Test void rateValidationAndNoOverwrite() {
        md.createRate(rr("USD", "INR", "2026-04-01", "80"), "u");
        assertThrows(PlatformException.Conflict.class, () -> md.createRate(rr("USD", "INR", "2026-04-01", "81"), "u"));
        assertThrows(PlatformException.Invalid.class, () -> md.createRate(rr("USD", "USD", "2026-04-01", "1"), "u"));
        assertThrows(PlatformException.Invalid.class, () -> md.createRate(rr("USD", "ZZZ", "2026-04-01", "1"), "u"));
        assertThrows(PlatformException.Invalid.class, () -> md.createRate(rr("USD", "INR", "2026-04-02", "0"), "u"));
        assertThrows(PlatformException.Invalid.class, () -> md.createRate(rr("USD", "INR", "2026-04-02", "-3"), "u"));
        assertThrows(PlatformException.Invalid.class, () -> md.createRate(rr("USD", "INR", "2026-04-02", "0.00000000001"), "u"));
        assertEquals(1, md.rates(null, null, null, null).size());
    }

    @Test void currencyMathRoundsHalfUpInExactArithmeticAcrossMinorUnits() {
        var one = new java.math.BigDecimal("0.5");
        assertEquals(1, com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath.convert(1, 2, 2, one));      // 0.5 minor -> 1
        assertEquals(2, com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath.convert(3, 2, 2, one));      // 1.5 -> 2
        assertEquals(832500, com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath.convert(100, 0, 2, new java.math.BigDecimal("83.25")));   // JPY 100 -> 8,325.00 INR
        assertEquals(1, com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath.convert(8325, 2, 0, new java.math.BigDecimal("0.0120120120")));
        assertThrows(ArithmeticException.class, () -> com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath.convert(Long.MAX_VALUE, 2, 2, new java.math.BigDecimal("10")));
    }
}
