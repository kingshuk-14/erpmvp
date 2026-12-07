package com.alphaxine.alphavyne.mm.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Reservations that another module raises on its own cost object (MM-014): Production reserves the components of a released production order, Plant Maintenance the spare parts
 * of a released maintenance order. Materials stays the owner of the reservation document and of stock; the calling module owns the cost object, which Materials validates through
 * {@link CostObjectCheck}. Every method joins the caller's transaction and acts as the given user without asking for MM permissions: the caller has already checked its own.
 * Quantities are whole thousandths.
 */
public interface ReservationApi {
    record Line(String material, long qtyMilli) {}

    /** @param number the reservation (null when nothing could be reserved); @param created false when an open reservation of the cost object already existed and was kept;
     *  @param reserved what the reservation now earmarks; @param shortfall what could not be earmarked because stock not already reserved did not cover it. */
    record Reserved(String number, boolean created, List<Line> reserved, List<Line> shortfall) {}

    /** @param costObjectType PRODUCTION_ORDER or MAINTENANCE_ORDER (others are validated by their owners too); @param storageLocation optional. */
    record Request(String costObjectType, String costObject, String companyCode, String plant, String storageLocation, LocalDate requiredDate, List<Line> lines, String note) {}

    /**
     * Earmarks plant stock for the cost object: one reservation per cost object. A line is reserved up to the stock that other open reservations do not already hold; the rest is
     * returned as shortfall (the caller shows it to the planner). If the cost object already has an open reservation it is kept unchanged. Throws a 422 when the cost object is not
     * valid for reservations (unknown, closed, other company).
     */
    Reserved reserve(Request request, String actor);

    /** The open (OPEN or PARTIALLY_ISSUED) reservation of the cost object, if any. */
    Optional<String> openReservation(String costObjectType, String costObject);

    /**
     * Records that the calling module issued {@code qtyMilli} of the material for the cost object against the reservation (clamped to what is still open on that line; nothing happens
     * when the material is not on it). The reservation moves to PARTIALLY_ISSUED or ISSUED and is linked in the document flow to {@code issuedByType}/{@code issuedById} (the caller's order).
     */
    void consume(String reservation, String material, long qtyMilli, String issuedByType, String issuedById, String actor);

    /** Releases what is still open: an untouched reservation is cancelled, a partly issued one is closed. Nothing happens when the cost object has no open reservation. */
    void release(String costObjectType, String costObject, String reason, String actor);
}
