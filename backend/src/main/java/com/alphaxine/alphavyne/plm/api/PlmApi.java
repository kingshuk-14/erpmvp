package com.alphaxine.alphavyne.plm.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** What Production Planning and Costing may ask of the product master: the released bill of material and routing valid on a date. Quantities are whole thousandths. */
public interface PlmApi {
    record Component(String material, long qtyMilli, String uom, long scrapBp) {}

    record BomView(String number, String version, String material, String plant, long baseQtyMilli, String uom, List<Component> components) {}

    /** @param setupMinutesMilli minutes per order; @param runMinutesMilli minutes per base unit of the product. */
    record Operation(long no, String workCentre, String costCentre, String description, long setupMinutesMilli, long runMinutesMilli) {}

    record RoutingView(String number, String version, String material, String plant, List<Operation> operations) {}

    /** The BOM released (or superseded) that is valid on the date. */
    Optional<BomView> releasedBom(String material, String plant, LocalDate on);

    Optional<RoutingView> releasedRouting(String material, String plant, LocalDate on);

    /** A BOM by its number when it is released or superseded (production versions, gap wave 4); empty otherwise. */
    default Optional<BomView> bomByNumber(String number) { return Optional.empty(); }

    /** A routing by its number when it is released or superseded (production versions, gap wave 4); empty otherwise. */
    default Optional<RoutingView> routingByNumber(String number) { return Optional.empty(); }

    /** Materials that have a BOM valid on the date in the plant (for mass costing); empty when the implementation cannot list. */
    default List<String> productsWithReleasedBom(String plant, LocalDate on) { return List.of(); }

    /** @param hoursPerDay available hours per working day (0 = not set) */
    record WorkCentre(String code, String name, String plant, long hoursPerDay) {}

    /** Active work centres of a plant (all plants when null) with their daily capacity. */
    default List<WorkCentre> workCentres(String plant) { return List.of(); }
}
