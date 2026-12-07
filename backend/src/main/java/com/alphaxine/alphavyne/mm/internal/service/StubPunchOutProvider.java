package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.PunchOutProvider;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Built-in stand-in for a supplier punch-out site (MM-010): it opens no connection. The session URL is a stub:// address; the "returned cart" is text with one line per item,
 * {@code sku;quantity;unit price in minor units;currency[;unit[;description]]}. A real cXML or OCI adapter replaces it behind the same interface (approval A-120).
 */
@Component
public class StubPunchOutProvider implements PunchOutProvider {
    @Override public String id() { return "STUB"; }

    @Override
    public Session start(Setup s) { return new Session(s.sessionRef(), "stub://punchout/" + s.vendor() + "/" + s.sessionRef()); }

    @Override
    public List<CartLine> parseReturn(String payload) {
        List<CartLine> out = new ArrayList<>();
        int n = 0;
        for (String raw : payload == null ? new String[0] : payload.replace("\r", "").split("\n")) {
            if (raw.isBlank()) continue;
            n++;
            String[] p = raw.split(";", -1);
            if (p.length < 4) throw new IllegalArgumentException("line " + n + " needs sku;quantity;unit price;currency");
            try {
                out.add(new CartLine(p[0].trim(), p.length > 5 ? p[5].trim() : null, p.length > 4 && !p[4].isBlank() ? p[4].trim() : null, new BigDecimal(p[1].trim()), Long.parseLong(p[2].trim()), p[3].trim()));
            } catch (NumberFormatException e) { throw new IllegalArgumentException("line " + n + " has a quantity or price that is not a number"); }
        }
        return out;
    }
}
