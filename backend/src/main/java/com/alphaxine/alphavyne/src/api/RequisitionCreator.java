package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;

/**
 * What Sourcing needs from Purchasing to turn a guided request into a purchase requisition (SRC-059). Sourcing may not import Materials, so Materials implements this interface (mm.internal) and Sourcing calls it. The requisition is created
 * as a draft for the caller, with the caller's own permissions.
 */
public interface RequisitionCreator {
    /** One requested line: the (service) material, the quantity in thousandths, the unit, an estimated unit price (minor units, or null), the needed-by date (ISO or null) and the cost object (or null). */
    record Line(String material, long qtyMilli, String uom, Long estimatedPrice, String requiredDate, String costObject) {}

    record Request(String companyCode, String plant, String currency, String requester, String note, List<Line> lines) {}

    /** Creates a draft purchase requisition and returns its number. */
    String create(Request request, Principal by);
}
