package com.alphaxine.alphavyne.mm.api;

import java.util.Optional;

/** Adapter for an external supplier-risk feed (financial health, geopolitical or logistics exposure; MM-008). The built-in STUB reads signals typed in by the risk team; a real feed needs a paid third party and approval A-121. */
public interface ExternalRiskProvider {
    /** @param score 0 to 100, higher is riskier; @param source where the signal comes from. */
    record Signal(long score, String source, String asOf) {}

    String id();

    Optional<Signal> assess(String vendor);
}
