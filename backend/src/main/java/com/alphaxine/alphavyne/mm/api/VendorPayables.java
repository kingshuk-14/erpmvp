package com.alphaxine.alphavyne.mm.api;

import java.util.List;

/**
 * Open vendor invoices as Finance holds them (MM-084 MSME payment tracking). Finance implements this interface (a read of the payable open items); Materials reads it. The default in Materials reports {@code available() == false} and the report
 * then refuses to run (fail closed) instead of showing an empty, reassuring list. Amounts are minor units.
 */
public interface VendorPayables {
    record OpenItem(String company, String vendor, String invoiceRef, String invoiceDate, String dueDate, String currency, long open) {}

    boolean available();

    List<OpenItem> openItems(String company);
}
