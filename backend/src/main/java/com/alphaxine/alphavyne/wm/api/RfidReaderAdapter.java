package com.alphaxine.alphavyne.wm.api;

import java.util.List;

/**
 * Seam for RFID readers (WM-002). A reader integration (fixed portal, handheld, a middleware speaking LLRP or a vendor API) returns one batch of tag reads for a zone; the batch is
 * then processed like any scan event. The shipped adapter {@code STUB} simulates a tag field and reads no hardware (approval A-220). Tags are EPC SGTIN-96 (hex or pure-identity URN).
 */
public interface RfidReaderAdapter {
    String id();

    List<Read> readBatch(String zone, List<Simulated> simulated);

    record Read(String epc, Integer rssi, String at) {}

    /** What the stub should "see": a GTIN-14 and how many tagged items. Real adapters ignore it. */
    record Simulated(String gtin14, int count) {}
}
