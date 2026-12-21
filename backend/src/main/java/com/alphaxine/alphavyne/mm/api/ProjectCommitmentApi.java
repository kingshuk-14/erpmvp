package com.alphaxine.alphavyne.mm.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Open purchasing commitments charged to a project (PS-015): the value of released purchase order lines that name the project as their cost object and are not yet received
 * (ordered minus received quantity, at the order price, net of tax). Read only; the Project System shows them next to budget and actual and, when availability control is told to,
 * counts them against the budget.
 */
public interface ProjectCommitmentApi {
    /** One open purchase order line. {@code wbs} may be null (charged to the project as a whole). {@code po} is the order number, or the requisition number when {@code source} is PR (wave W1, while mm.w1.line_cost_objects is on). {@code costElement} is the line's service type, else the material. */
    record Commitment(String po, long line, String project, String wbs, String costElement, LocalDate expected, long openValue, String currency, String source) {
        /** An open purchase order line (source PO). */
        public Commitment(String po, long line, String project, String wbs, String costElement, LocalDate expected, long openValue, String currency) { this(po, line, project, wbs, costElement, expected, openValue, currency, "PO"); }
    }

    /** Every open commitment of the project, oldest purchase order first. */
    List<Commitment> openFor(String project);
}
