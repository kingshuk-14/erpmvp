package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;

/**
 * What Sourcing needs from Materials to turn an accepted supplier invoice into a draft vendor invoice for verification (SRC-046). Sourcing may not import Materials, so Materials implements this interface (mm.internal).
 */
public interface SupplierInvoiceCreator {
    record Line(long poLine, long qtyMilli, long unitPrice, long taxAmount) {}

    record Request(String po, String vendor, String invoiceNumber, String invoiceDate, String currency, long grossAmount, boolean reverseCharge, List<Line> lines) {}

    /** Creates the draft invoice and returns its number. */
    String createDraft(Request request, Principal by);
}
