package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * GST determination from CONFIGURED data only (A-1303). Callers check {@link #enabled} first; with the switch off (default) documents behave exactly as before. When it is on and the rules
 * are not signed, every call refuses (fail closed). Phase 2 (NOT built): e-invoice IRN/QR, e-way bill, GST returns; hook points are the register ({@link #register}) and
 * {@code fi.api.EInvoiceProvider} / {@code EWayBillProvider}, which this engine never calls.
 */
public interface GstApi {
    String PHASE2_NOTE = "Phase 2, not built: e-invoice (IRN/QR), e-way bill and GST returns. The tax register is the data they will read.";

    /** One document line to determine: item key (material or service key) and base in minor units; hsn and taxCode are optional overrides. */
    record LineIn(int lineNo, String itemKey, String hsn, String taxCode, long baseMinor) {}

    /**
     * @param direction FiTax.OUTPUT (sales) or FiTax.INPUT (purchase)
     * @param partner customer or vendor number
     * @param supplyType free token matched against the rule tables (blank = none)
     * @param typedPlaceOfSupply a place of supply typed on the document (used by a TYPED rule; a different result is refused)
     * @param forceScope credit documents keep the scope of the invoice they credit (blank = determine)
     */
    record Request(String companyCode, String direction, LocalDate date, String partner, String supplyType, boolean reverseCharge, String typedPlaceOfSupply, String shipToState,
                   String registration, String forceScope, List<LineIn> lines) {}

    record ComponentOut(String rule, String component, long rateBp, long taxMinor, String determinationKey, String itcStatus, String rcmKey) {}

    record LineOut(int lineNo, String hsn, String taxCode, long baseMinor, long taxMinor, String itcStatus, String itcReason, List<ComponentOut> components) {}

    record Result(String direction, String registration, String supplierGstin, String supplierState, String recipientGstin, String recipientState, String placeOfSupply, String scope,
                  boolean reverseCharge, String reverseChargeReason, long baseMinor, long taxMinor, List<LineOut> lines, String supplierName, String supplierAddress, String recipientName) {}

    boolean enabled(String companyCode);

    /** @throws com.alphaxine.alphavyne.platform.common.PlatformException.Invalid whenever something needed is not configured (nothing is guessed) */
    Result determine(Request r);

    /**
     * Determines for document lines (maps with the keys given) and writes the answer back: each line gets hsn, taxCode, taxAmount, taxComponents (and itcStatus); returns the
     * header facts to store on the document under "gst".
     * @param itemKey line field holding the material or service key (may be null); baseKey the net amount field; hsnKeys line fields that may hold an HSN/SAC (first non-blank wins)
     */
    Map<String, Object> applyToDocument(Request header, List<Map<String, Object>> lines, String itemKey, String baseKey, String... hsnKeys);

    /** Writes the tax register of a posted document (one record per line and component). {@code sign} is -1 for a credit document. Idempotent per source. */
    void register(String companyCode, String sourceKind, String sourceNumber, String fiNumber, LocalDate date, int sign, String partner, Map<String, Object> gstHeader, List<Map<String, Object>> lines);

    /** Marks the register of a cancelled document as voided on {@code on}; no-op when nothing was registered. */
    void voidRegister(String companyCode, String sourceKind, String sourceNumber, LocalDate on, String reason);
}
