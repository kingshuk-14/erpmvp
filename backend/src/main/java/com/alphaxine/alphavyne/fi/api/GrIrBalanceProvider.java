package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/**
 * What Materials Management tells Finance about the goods received and not yet invoiced (GR/IR), line by line, so Finance can propose and post the clearing of old balances (FI-045). Read only. A provider that
 * cannot answer throws; Finance never assumes an empty list means nothing is open.
 */
public interface GrIrBalanceProvider {
    /** @param balance received and not invoiced, in minor units of the order currency; positive = a credit balance on the GR/IR account. */
    record Item(String po, long poLine, String vendor, String currency, long balance, LocalDate oldestReceipt, long ageDays) {}

    List<Item> balances(String companyCode, LocalDate asOf);
}
