package com.alphaxine.alphavyne.mm.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Open purchasing commitments charged to cost centres (CO-025, CO-047, wave W1): the value of released purchase order lines that name a cost centre as their cost object and are not yet received (ordered minus received
 * quantity at the order price, net of tax), and of the lines of approved purchase requisitions that are not yet converted (quantity at the estimated price) while mm.w1.line_cost_objects is on. Read only. Controlling adapts it
 * to its own source interface (co.api.CoCommitmentSource): purchasing cannot import controlling, because controlling already imports purchasing.
 */
public interface CostCentreCommitmentApi {
    /** {@code source} is PO or PR; {@code document} the order or requisition number. {@code costElement} is the line's service type, else the material. */
    record Commitment(String source, String document, long line, String costCentre, String companyCode, String costElement, LocalDate expected, long openValue, String currency) {}

    /** Every open commitment of the company code charged to a cost centre, oldest document first. */
    List<Commitment> openFor(String companyCode);
}
