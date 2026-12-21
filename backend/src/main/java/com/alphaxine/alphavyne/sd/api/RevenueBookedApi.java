package com.alphaxine.alphavyne.sd.api;

import java.time.LocalDate;
import java.util.List;

/** Read only (A-1301): the revenue that Sales billing has booked to the ledger, per document, so that Project System can compare it with the revenue it recognises. Credit memos are negative. */
public interface RevenueBookedApi {
    /** @param revenue the amount credited to revenue by the document (negative for a credit memo); @param revenueContract the contract (performance obligation) it names, or null. */
    record Booked(String document, String type, LocalDate date, String project, String revenueContract, long revenue, String currency, String companyCode) {}

    List<Booked> booked(String companyCode, LocalDate to);
}
