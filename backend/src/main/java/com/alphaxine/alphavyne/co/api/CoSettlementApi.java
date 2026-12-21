package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;
import java.util.Map;

/**
 * What Controlling offers other modules for receiving settled cost (PS-034, CO-046): a cost centre, an internal order or a profitability segment of an operating concern. Implemented by Controlling; Project System
 * calls it so that it never writes Controlling documents itself. Every call joins the caller's transaction and records {@code source}, so {@link #reverseBySource} can undo exactly what one settlement did.
 */
public interface CoSettlementApi {
    /** @param type COST_CENTRE, ORDER or SEGMENT; code = cost centre, internal order number or operating concern; amount may be negative (a credit); characteristics only for SEGMENT (KEY to VALUE); valueField optional for SEGMENT */
    record Receipt(String type, String code, String companyCode, LocalDate date, long amount, String currency, String source, String text, Map<String, String> characteristics, String valueField, String fromProject, String fromWbs) {}

    /** Checks the receiver without posting; returns the problems (empty = it can receive). */
    java.util.List<String> check(String type, String code, String companyCode, Map<String, String> characteristics, String valueField);

    void receive(Receipt receipt, String actor);

    /** Posts the opposite of everything this source posted to Controlling (cost-centre actuals and profitability lines); a source that posted nothing is not an error. */
    void reverseBySource(String companyCode, String source, LocalDate date, String actor);
}
