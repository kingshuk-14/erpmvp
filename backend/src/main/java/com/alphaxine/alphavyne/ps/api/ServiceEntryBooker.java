package com.alphaxine.alphavyne.ps.api;

import java.util.List;

/**
 * What Materials Management offers Projects for booking an approved service entry sheet as a service receipt against a purchase order line (PS-051). No implementation ships in this module: until Materials
 * Management provides one, booking a sheet fails closed and the sheet stays approved. Implementations post through Finance; this module never does.
 */
public interface ServiceEntryBooker {
    record Line(String description, long qtyMilli, long unitPrice) {}

    /** @return the number of the service receipt that was created. */
    String book(String companyCode, String purchaseOrder, long poLine, String sheet, List<Line> lines, String by);
}
