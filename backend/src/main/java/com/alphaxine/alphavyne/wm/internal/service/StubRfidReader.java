package com.alphaxine.alphavyne.wm.internal.service;

import com.alphaxine.alphavyne.wm.api.RfidReaderAdapter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Stub RFID reader (A-220): simulates the tag field in front of a reader (company prefix assumed 7 digits, serials 1..n) and reads no hardware. */
@Component
public class StubRfidReader implements RfidReaderAdapter {
    @Override public String id() { return "STUB"; }

    @Override
    public List<Read> readBatch(String zone, List<Simulated> simulated) {
        List<Read> out = new ArrayList<>();
        if (simulated == null) return out;
        for (Simulated s : simulated) {
            if (s.count() < 0 || s.count() > 5000) throw new IllegalArgumentException("Simulated count must be 0 to 5000.");
            for (int i = 1; i <= s.count(); i++) out.add(new Read(Sgtin96.encode(Gs1.gtin14(s.gtin14()), 7, 1, i), -50 - (i % 20), null));
        }
        return out;
    }
}
