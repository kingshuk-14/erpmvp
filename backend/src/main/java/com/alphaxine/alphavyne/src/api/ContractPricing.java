package com.alphaxine.alphavyne.src.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** What other modules (purchasing) may know about sourcing contracts: agreed prices. Reads only; the contract is owned by sourcing. */
public interface ContractPricing {
    record ContractLine(String material, String uom, long price, long maxQtyMilli) {}

    record Contract(String number, String vendor, String companyCode, String currency, LocalDate validFrom, LocalDate validTo, String status, List<ContractLine> lines) {}

    Optional<Contract> contract(String number);

    /**
     * The agreed unit price (minor units) of {@code material} under the contract on {@code on}.
     * Throws a 422 {@code PlatformException} if the contract does not exist, is not active on that date, belongs to another vendor or does not list the material.
     */
    long priceFor(String contract, String vendor, String material, LocalDate on);

    /** @param status OPEN, RELEASED (an order was raised from it) or CANCELLED. */
    record ScheduleLine(long lineNo, String material, String uom, LocalDate date, long qtyMilli, String status, String po) {}

    /** The delivery schedule of a scheduling agreement (empty for a plain contract). */
    default List<ScheduleLine> schedule(String contract) { return List.of(); }

    /** Marks open schedule lines as released to the purchase order {@code po}. Throws 409 for a line that is not open. Called by purchasing in the transaction that creates the order. */
    default void markScheduleReleased(String contract, List<Long> lineNos, String po, String actor) { throw new UnsupportedOperationException("Scheduling agreements are not supported by this implementation."); }

    /** The value cap of the contract in minor units (wave B2, SRC-037); 0 when it has none or the contract controls are switched off. */
    default long valueCap(String contract) { return 0; }
}
