package com.alphaxine.alphavyne.mm.api;

import java.util.List;

/**
 * Planned requirements of production planning that need a purchase (MM-029). Production planning (net-requirements planning) implements this interface; Materials reads it and creates draft requisitions. The default in Materials reports
 * {@code available() == false}, and the action then refuses to run. Quantities are whole thousandths.
 */
public interface PlannedRequirements {
    record Planned(String material, String plant, long qtyMilli, String uom, String neededBy, String source) {}

    boolean available();

    List<Planned> open(String plant);
}
