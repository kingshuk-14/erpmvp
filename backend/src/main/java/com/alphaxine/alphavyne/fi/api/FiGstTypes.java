package com.alphaxine.alphavyne.fi.api;

import static com.alphaxine.alphavyne.fi.api.FiDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** GST master data and rule tables (A-1303) as reference kinds. All ship EMPTY; every value is loaded by the customer or the tax adviser (Admin Console or CSV importers). */
final class FiGstTypes {
    private FiGstTypes() {}

    static List<RefKind> refKinds() {
        Field from = new Field("validFrom", "Valid from", Type.DATE, true), to = new Field("validTo", "Valid to (blank = open)", Type.DATE, false);
        return List.of(
                new RefKind(MODULE, FiGst.GST_STATE, "GST state codes (code = the state code exactly as used in GSTINs and places of supply; you load the list, none ships)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("shortName", "Short name (optional)", Type.TEXT, false), new Field("note", "Note", Type.TEXT, false)), "gststate"),
                new RefKind(MODULE, FiGst.GST_REGISTRATION, "Business places: the GSTIN registration of a company code in a state (code = your id). One company code may hold several, one per state",
                        List.of(new Field("companyCode", "Company code", Type.COMPANY, true), Field.ref("stateCode", "State", true, FiGst.GST_STATE), new Field("gstin", "GSTIN", Type.TEXT, true),
                                new Field("registrationType", "Registration type (your own token, matched by the rule tables)", Type.TEXT, true), new Field("legalName", "Legal name printed on invoices", Type.TEXT, false),
                                new Field("address", "Address printed on invoices", Type.TEXT, false), new Field("isDefault", "Default registration of the company code", Type.BOOL, false), from, to), "gstregistration"),
                new RefKind(MODULE, FiGst.GST_PARTY, "GST data of a customer or vendor (code = the business partner number): GSTIN, state and registration type",
                        List.of(Field.ref("stateCode", "State", true, FiGst.GST_STATE), new Field("gstin", "GSTIN (blank for an unregistered party)", Type.TEXT, false),
                                new Field("registrationType", "Registration type (your own token, for example the one your reverse-charge rules use)", Type.TEXT, true), new Field("legalName", "Legal name", Type.TEXT, false)), "gstparty"),
                new RefKind(MODULE, FiGst.GST_HSN, "HSN / SAC master (code = the HSN or SAC code; you load the list)",
                        List.of(new Field("description", "Description", Type.TEXT, true), new Field("supplyType", "Supply type token (optional)", Type.TEXT, false), new Field("uqc", "Unit of quantity code (optional)", Type.TEXT, false)), "gsthsn"),
                new RefKind(MODULE, FiGst.GST_HSN_TAX, "Rate table: which tax code applies to an HSN/SAC over time (code = your row id). The rates are on the tax rules of the tax code",
                        List.of(Field.ref("hsn", "HSN / SAC", true, FiGst.GST_HSN), Field.ref("taxCode", "Tax code", true, FiTax.TAX_CODE), new Field("supplyType", "Supply type token (blank = any)", Type.TEXT, false), from, to), "gsthsntax"),
                new RefKind(MODULE, FiGst.GST_ITEM, "Item to HSN/SAC (code = material number or service key on the document line)",
                        List.of(Field.ref("hsn", "HSN / SAC", true, FiGst.GST_HSN), new Field("supplyType", "Supply type token (optional; default for the line)", Type.TEXT, false)), "gstitem"),
                new RefKind(MODULE, FiGst.GST_POS_RULE, "Place-of-supply rules (code = your id). The first rule by priority that fits direction, supply type and party registration type decides the place and the scope (same state INTRA, other INTER, or the scope you name)",
                        List.of(new Field("priority", "Priority (lowest first)", Type.NUMBER, true), Field.enumOf("direction", "Direction", true, FiTax.OUTPUT, FiTax.INPUT, FiTax.BOTH),
                                new Field("supplyType", "Supply type token (blank = any)", Type.TEXT, false), new Field("partyRegType", "Registration type of the other party (blank = any)", Type.TEXT, false),
                                Field.enumOf("placeBasis", "Place of supply is", true, FiGst.B_SUPPLIER, FiGst.B_RECIPIENT, FiGst.B_SHIPTO, FiGst.B_FIXED, FiGst.B_TYPED),
                                Field.ref("fixedState", "State (for FIXED)", false, FiGst.GST_STATE), new Field("scopeOverride", "Scope label to use whatever the states are (blank = INTRA or INTER from the states)", Type.TEXT, false), from, to,
                                new Field("note", "Note", Type.TEXT, false)), "gstposrule"),
                new RefKind(MODULE, FiGst.GST_RCM_RULE, "Reverse-charge rules for purchases (code = your id): a vendor invoice that fits is taxed on reverse charge",
                        List.of(new Field("supplyType", "Supply type token (blank = any)", Type.TEXT, false), new Field("partyRegType", "Registration type of the vendor (blank = any)", Type.TEXT, false),
                                new Field("hsnPrefix", "HSN / SAC starts with (blank = any)", Type.TEXT, false), new Field("reason", "Reason printed in the workings", Type.TEXT, true), from, to), "gstrcmrule"),
                new RefKind(MODULE, FiGst.GST_ITC_RULE, "Input tax credit rules (code = your id): the first rule by priority that fits decides ELIGIBLE, INELIGIBLE or BLOCKED",
                        List.of(new Field("priority", "Priority (lowest first)", Type.NUMBER, true), Field.ref("taxCode", "Tax code (blank = any)", false, FiTax.TAX_CODE), new Field("hsnPrefix", "HSN / SAC starts with (blank = any)", Type.TEXT, false),
                                new Field("supplyType", "Supply type token (blank = any)", Type.TEXT, false), Field.enumOf("status", "Credit status", true, FiGst.ELIGIBLE, FiGst.INELIGIBLE, FiGst.BLOCKED),
                                new Field("reason", "Reason shown in the workings", Type.TEXT, true), from, to), "gstitcrule"));
    }
}
