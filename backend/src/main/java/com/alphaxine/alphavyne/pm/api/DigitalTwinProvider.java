package com.alphaxine.alphavyne.pm.api;

import java.time.Instant;
import java.util.Map;

/**
 * Adapter seam to a digital-twin platform (PM-010): given the twin identifier stored on the equipment, return the twin's current state. The shipped provider (LOCAL) builds the state
 * from the sensor readings AlphaVyne already holds; a connector to Azure Digital Twins, AWS IoT TwinMaker or a plant historian is another implementation, switched on by
 * configuration pm.twin.provider (needs credentials and a data-egress decision, approval A-321). Only the twin id and the equipment number are passed.
 */
public interface DigitalTwinProvider {
    String id();

    /** @return the state, or a state with status UNREACHABLE and a reason; never throws for an unknown twin. */
    TwinState state(String twinId, String equipment);

    /** @param status ONLINE, STALE (no reading in the stale window), NO_DATA or UNREACHABLE; @param values latest value per measure. */
    record TwinState(String twinId, String provider, String status, Instant asOf, Map<String, Double> values, String detail) {}
}
