package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.wm.api.RfidReaderAdapter;
import com.alphaxine.alphavyne.wm.internal.service.Gs1;
import com.alphaxine.alphavyne.wm.internal.service.ScanService;
import com.alphaxine.alphavyne.wm.internal.service.Sgtin96;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WM-002: GS1 and SGTIN-96 decoding, and the scan-driven inbound, outbound and cycle-count processes (in-memory stores). */
class WmScanTest {
    @Test void gs1ElementStringsAreParsedAndCheckDigitsEnforced() {
        Gs1.Parsed p = Gs1.parse("(01)09501101530003(17)271231(10)AB-123(21)SN9");
        assertTrue(p.valid(), p.errors().toString());
        assertEquals("09501101530003", p.gtin14()); assertEquals("AB-123", p.batch()); assertEquals("SN9", p.serial()); assertEquals("2027-12-31", p.expiry());
        // raw form with FNC1 between variable elements and a symbology prefix
        Gs1.Parsed raw = Gs1.parse("]C1" + "0109501101530003" + "10LOT7" + Gs1.GS + "21S1" + "3710");
        assertTrue(raw.valid(), raw.errors().toString());
        assertEquals("LOT7", raw.batch()); assertEquals("S13710", raw.serial(), "a variable-length element runs to the end of the data");
        assertFalse(Gs1.parse("(01)09501101530004").valid(), "wrong check digit");
        assertFalse(Gs1.parse("(01)09501101530003(17)271341").valid(), "month 13");
        assertFalse(Gs1.parse("(99)123").valid(), "unsupported AI is not guessed");
        assertEquals("2028-02-29", Gs1.date("280200"), "day 00 is the end of the month");
        Gs1.Parsed bare = Gs1.parse("4006381333931");
        assertTrue(bare.valid()); assertEquals("04006381333931", bare.gtin14());
        assertFalse(Gs1.parse("4006381333932").valid());
        assertEquals("BIN-1", Gs1.parse("BIN-1").ais().get("code"));
        assertFalse(Gs1.parse("A\u0001B").valid(), "control characters refused");
        assertEquals(6L, Gs1.parse("(01)09501101530003(37)6").count());
    }

    @Test void sgtin96TagsDecodeToGtinAndSerial() {
        // GS1 EPC Tag Data Standard example: urn:epc:tag:sgtin-96:3.0614141.812345.6789
        Sgtin96.Tag t = Sgtin96.decode("3074257BF7194E4000001A85").orElseThrow();
        assertEquals("80614141123458", t.gtin14()); assertEquals("6789", t.serial());
        assertEquals("3074257BF7194E4000001A85", Sgtin96.encode("80614141123458", 7, 3, 6789));
        assertEquals("80614141123458", Sgtin96.decode("urn:epc:id:sgtin:0614141.812345.6789").orElseThrow().gtin14());
        assertTrue(Sgtin96.decode("3174257BF7194E4000001A85").isEmpty(), "other header");
        assertTrue(Sgtin96.decode("nonsense").isEmpty());
    }

    @Test void inboundScanConfirmsPutawayTasksOnceAndHonoursTheBinRules() {
        WmEnv e = WmEnv.create();
        e.warehouse.receive("1010", "0002", e.m1, 100_000, "GR-1", "t");
        e.warehouse.receive("1010", "0002", e.m1, 40_000, "GR-2", "t");
        Doc s = e.session("INBOUND", "GR-1", false);
        // wrong quantity, unknown barcode, unknown bin, non-GS1 text
        var r = e.scan(s, WmEnv.ev("ref-0000001", "4006381333931", "A2", "60"), WmEnv.ev("ref-0000002", "4006381333948", "A2", "1"), WmEnv.ev("ref-0000003", "4006381333931", "ZZ9", "100"), WmEnv.ev("ref-0000004", "(01)09501101530004", "A2", "1"));
        assertEquals(List.of("REJECTED", "REJECTED", "REJECTED", "REJECTED"), r.stream().map(x -> x.get("status")).toList());
        assertTrue(String.valueOf(r.get(0).get("message")).contains("scan exactly a task quantity"), r.get(0).toString());
        assertTrue(String.valueOf(r.get(1).get("message")).contains("not in the barcode map"));
        assertTrue(String.valueOf(r.get(3).get("message")).contains("Check digit"));
        // the right quantity into a bin other than the suggestion (A2), referencing only GR-1
        var ok = e.scan(s, WmEnv.ev("ref-0000005", "4006381333931", "bin:a2", "100"));
        assertEquals("APPLIED", ok.get(0).get("status"), ok.toString());
        assertEquals(100, e.inBin(e.m1, "A2"));
        assertEquals(1, e.tasks("PUTAWAY", "OPEN").size(), "the task of GR-2 is untouched");
        // replaying the same event after a lost response changes nothing
        assertEquals("DUPLICATE", e.scan(s, WmEnv.ev("ref-0000005", "4006381333931", "A2", "100")).get(0).get("status"));
        assertEquals(100, e.inBin(e.m1, "A2"));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("wm", "SCANSESSION", ErpEnv.m("process", "INBOUND", "plant", "1010", "storageLocation", "9999"), null, e.user), "unmanaged location");
        e.act("wm", "SCANSESSION", s.number(), "close", e.user);
        Doc closed = e.engine.get("wm", "SCANSESSION", s.number(), e.user);
        assertEquals("CLOSED", closed.status()); assertEquals(1L, Data.lng(closed.data(), "appliedCount")); assertEquals(4L, Data.lng(closed.data(), "rejectedCount"));
        assertThrows(PlatformException.Conflict.class, () -> e.scan(s, WmEnv.ev("ref-0000009", "4006381333931", "A2", "40")), "a closed session takes no scans");
    }

    @Test void outboundScanVerifiesTheBinAndConfirmsThePickAndCaseBarcodesScaleTheQuantity() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 50, "GR-1", "A1");
        e.stock(e.m2, 120, "GR-2", "A2");
        e.warehouse.pickTasks("1010", "0002", e.m1, 20_000, "DL-1", "t");
        e.warehouse.pickTasks("1010", "0002", e.m2, 12_000, "DL-1", "t");
        Doc s = e.session("OUTBOUND", "DL-1", false);
        var wrongBin = e.scan(s, WmEnv.ev("ref-0000001", "4006381333931", "A2", "20")).get(0);
        assertEquals("REJECTED", wrongBin.get("status"));
        assertTrue(String.valueOf(wrongBin.get("message")).contains("Wrong bin"), wrongBin.toString());
        assertEquals("APPLIED", e.scan(s, WmEnv.ev("ref-0000002", "4006381333931", "A1", "20")).get(0).get("status"));
        // m2's barcode is a case of 6: two cases scanned = 12 units; the GS1 count AI works the same way
        assertEquals("APPLIED", e.scan(s, WmEnv.ev("ref-0000003", "9501101530003", "A2", "2")).get(0).get("status"));
        assertEquals(20, e.inBin(e.m1, "I1")); assertEquals(12, e.inBin(e.m2, "I1")); assertEquals(30, e.inBin(e.m1, "A1"));
        assertEquals("REJECTED", e.scan(s, WmEnv.ev("ref-0000004", "4006381333931", "A1", "1")).get(0).get("status"), "nothing left to pick");
    }

    @Test void aCycleCountComputesVariancesAgainstBookAndProposesDueBins() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 100, "GR-1", "A1");
        e.stock(e.m2, 30, "GR-2", "A1");
        e.stock(e.m1, 10, "GR-3", "A2");
        assertEquals(3, e.core.dueBins("1010", "0002").size(), "never counted: all storage bins are due");
        Doc s = e.session("COUNT", null, false);
        var res = e.scan(s, WmEnv.ev("ref-0000001", "4006381333931", "A1", "60"), WmEnv.ev("ref-0000002", "4006381333931", "A1", "39"), WmEnv.ev("ref-0000003", "4006381333931", "A2", "10"));
        assertTrue(String.valueOf(res.get(0).get("message")).contains("book 100"), res.get(0).toString());
        e.act("wm", "SCANSESSION", s.number(), "close", e.user);
        List<Map<String, Object>> v = rows(e.engine.get("wm", "SCANSESSION", s.number(), e.user));
        assertEquals(3, v.size(), "A1/m1, A1/m2 (not counted in a counted bin = 0), A2/m1");
        Map<String, Object> a1m1 = v.stream().filter(x -> "A1".equals(x.get("bin")) && e.m1.equals(x.get("material"))).findFirst().orElseThrow();
        assertEquals(-1000L, Data.lng(a1m1, "diffMilli")); assertEquals(100L, Data.lng(a1m1, "diffBp")); assertEquals("WITHIN_TOLERANCE", a1m1.get("status"));
        assertEquals("RECOUNT_REQUIRED", v.stream().filter(x -> e.m2.equals(x.get("material"))).findFirst().orElseThrow().get("status"));
        assertEquals("MATCH", v.stream().filter(x -> "A2".equals(x.get("bin"))).findFirst().orElseThrow().get("status"));
        assertEquals(100, e.inBin(e.m1, "A1"), "a count posts nothing: book stock is unchanged");
        List<Map<String, Object>> due = e.core.dueBins("1010", "0002");
        assertEquals(List.of("A3"), due.stream().map(x -> x.get("bin")).toList(), "counted bins are not due until the interval passes");
        e.clock.advance(java.time.Duration.ofDays(31));
        assertEquals(3, e.core.dueBins("1010", "0002").size());
        // blind: the book quantity is not revealed to the counter
        Doc blind = e.session("COUNT", null, true);
        assertFalse(String.valueOf(e.scan(blind, WmEnv.ev("ref-0000011", "4006381333931", "A1", "5")).get(0).get("message")).contains("book"));
        assertThrows(PlatformException.Invalid.class, () -> e.act("wm", "SCANSESSION", e.session("COUNT", null, false).number(), "close", e.user), "closing an empty count");
        assertThrows(PlatformException.Invalid.class, () -> e.session("INBOUND", null, true), "only a count can be blind");
    }

    @SuppressWarnings("unchecked") private static List<Map<String, Object>> rows(Doc d) { return (List<Map<String, Object>>) d.data().get("variances"); }

    @Test void anRfidBatchCountsEachTagOnceReplacesEarlierCountsAndReportsUnreadableTags() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 12, "GR-1", "A1");
        Doc s = e.session("COUNT", null, false);
        List<RfidReaderAdapter.Read> reads = e.scans.readRfid("STUB", "dock-1", List.of(new RfidReaderAdapter.Simulated("04006381333931", 12)));
        assertEquals(12, reads.size());
        List<String> epcs = new ArrayList<>(reads.stream().map(RfidReaderAdapter.Read::epc).toList());
        epcs.addAll(epcs.subList(0, 5));   // a portal reads some tags twice
        epcs.add("not-a-tag");
        var r = e.scans.submit(s.number(), List.of(new ScanService.Event("rfid-batch-1", null, "A1", null, "RFID", null, epcs)), e.user).get(0);
        assertEquals("APPLIED", r.get("status"), r.toString());
        e.scans.submit(s.number(), List.of(new ScanService.Event("rfid-batch-2", null, "A1", null, "RFID", null, epcs.subList(0, 12))), e.user);   // a fresh full read replaces, it does not add
        e.act("wm", "SCANSESSION", s.number(), "close", e.user);
        assertEquals(0L, Data.lng(rows(e.engine.get("wm", "SCANSESSION", s.number(), e.user)).get(0), "diffMilli"));
        // a batch with nothing readable is refused with the reason
        Doc s2 = e.session("COUNT", null, false);
        assertEquals("REJECTED", e.scans.submit(s2.number(), List.of(new ScanService.Event("rfid-batch-3", null, "A1", null, "RFID", null, List.of("zzz"))), e.user).get(0).get("status"));
        assertThrows(PlatformException.Invalid.class, () -> e.scans.readRfid("NOPE", "z", List.of()), "unknown reader adapter");
    }

    @Test void serialNumbersAreScannedOncePerSessionAndPalletLabelsAreRefusedHonestly() {
        WmEnv e = WmEnv.create();
        e.stock(e.m1, 5, "GR-1", "A1");
        Doc s = e.session("COUNT", null, false);
        var r = e.scan(s, WmEnv.ev("ref-0000001", "(01)04006381333931(21)SN1", "A1", null), WmEnv.ev("ref-0000002", "(01)04006381333931(21)SN1", "A1", null), WmEnv.ev("ref-0000003", "(00)106141411234567897", "A1", null));
        assertEquals("APPLIED", r.get(0).get("status"));
        assertTrue(String.valueOf(r.get(1).get("message")).contains("already scanned"), r.get(1).toString());
        assertTrue(String.valueOf(r.get(2).get("message")).contains("SSCC"), r.get(2).toString());
        assertNotNull(e.core.resolve("(01)04006381333931(10)L1(21)SN2").serial());
    }
}
