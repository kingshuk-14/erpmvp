package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Bank connectivity adapter (FI-011). Bank-facing formats and connections (MT940, BAI2, CAMT.053, Open Banking, host-to-host) need the bank's specifications and credentials
 * (rules B1, B2, B8, approval A-28), so only this interface and a stub exist. An adapter reports the bank's own balance of an account, which the cash position shows next to the book balance.
 */
public interface BankConnector {
    record BankBalance(String account, LocalDate asOf, long balance, String currency) {}

    String name();

    /** True when the adapter really talks to a bank. */
    boolean live();

    /** The bank's balance of the GL cash account as of the date, or empty when the bank cannot tell. */
    Optional<BankBalance> balance(String companyCode, String account, LocalDate asOf);

    /** Account statement lines or balances for a company are fetched by the bank import (FI-005); this adapter never moves money. */
    default List<BankBalance> balances(String companyCode, LocalDate asOf) { return List.of(); }
}
