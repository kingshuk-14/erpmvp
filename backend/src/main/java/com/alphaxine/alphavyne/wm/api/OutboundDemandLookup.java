package com.alphaxine.alphavyne.wm.api;

import java.util.List;

/** What the warehouse asks Sales about outbound demand, so that the warehouse does not depend on it. Implemented by Sales. */
public interface OutboundDemandLookup {
    /** One material line of a delivery that has not been picked yet (status DRAFT). */
    record Line(String delivery, String material, long qtyMilli) {}

    /** Lines of the plant's deliveries that are still in draft: no pick tasks exist for them, so inbound goods can go straight to them (cross-dock). */
    List<Line> openDeliveryLines(String plant, String storageLocation);

    /** True when the reference is a delivery or a sales order that has not been cancelled. */
    boolean exists(String reference);
}
