package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;
import java.util.List;

/**
 * SPI: open purchasing commitments charged to cost centres (CO-025, CO-047): the value of released purchase order lines that name a cost centre as their cost object and are not yet received (ordered minus
 * received quantity, at the order price, net of tax). Read only; Controlling shows them next to plan and actual. Implemented by the purchasing module (A-1704); until then no source is registered and the report shows no commitments.
 */
public interface CoCommitmentSource {
    /** One open purchase order line. {@code costElement} is the line's service type, else the material. */
    record Commitment(String po, long line, String costCentre, String companyCode, String costElement, LocalDate expected, long openValue, String currency) {}

    /** Every open commitment of the company code charged to a cost centre, oldest purchase order first. */
    List<Commitment> openFor(String companyCode);
}
