package com.alphaxine.alphavyne.src.api;

import java.util.List;

/**
 * What sourcing needs to know about the equipment a supplier delivered and how it behaves in service (supplier 360, SRC-004). Declared here and implemented by Plant Maintenance,
 * so sourcing never imports pm. Read-only; nothing is copied into sourcing.
 */
public interface AssetFacts {
    /** @param breakdowns breakdown notifications (not cancelled); @param openNotifications notifications not yet closed; @param lastBreakdown ISO date of the latest breakdown, null when none. */
    record SupplierAsset(String equipment, String name, String category, String plant, String status, long breakdowns, long openNotifications, String lastBreakdown) {}

    /** The equipment in the asset register whose supplier is {@code vendor}, by equipment number. */
    List<SupplierAsset> assetsOf(String vendor);
}
