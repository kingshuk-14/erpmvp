package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.PoTransmission;
import org.springframework.stereotype.Component;

/** Placeholder until the e-mail channel (WP-08) is installed: sends nothing, says so, and never claims a transmission. */
@Component
public class NoopPoTransmission implements PoTransmission {
    @Override public boolean available() { return false; }

    @Override public Outcome send(Message m) {
        return new Outcome(false, null, "No e-mail channel is connected, so nothing was sent. Download the PDF and send it to the vendor yourself.");
    }
}
