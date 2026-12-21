package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W4 Materials (second commercial pass): material master extension (MM-001), service master for service entry sheets (MM-050), evaluated receipt settlement as DRAFT invoices (MM-081), revaluation proposal
 * as a DRAFT document (MM-069) and movement account simulation (MM-070). Every switch defaults to off. Nothing here posts to the ledger: drafts are posted by the existing, approved documents.
 */
public final class MmW4 {
    private MmW4() {}

    public static final String MATERIAL_EXT = "MATERIAL_EXT", SERVICE_MASTER = "SERVICE_MASTER", ERS_VENDOR = "ERS_VENDOR", REVAL_BASIS = "REVAL_BASIS";
    public static final String[] REVAL_MODES = {"LOWER_OF", "MARKET"};

    public static final String CFG_MATERIAL_EXT = "mm.w4.material_ext", CFG_SERVICE_MASTER = "mm.w4.service_master", CFG_ERS = "mm.w4.ers_enabled", CFG_REVAL_PROPOSAL = "mm.w4.reval_proposal", CFG_REVAL_THRESHOLD_BP = "mm.w4.reval_threshold_bp",
            CFG_SIMULATE = "mm.w4.movement_simulation";
    public static final String P_ERS_RUN = "mm.ers.run", P_REVAL_PROPOSE = "mm.reval.propose", P_SIMULATE = "mm.movement.simulate";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_ERS_RUN, "Propose and create DRAFT vendor invoices from goods receipts of vendors that agreed to evaluated receipt settlement (nothing is posted)"),
                new PermissionDef(P_REVAL_PROPOSE, "Propose a revaluation from reference prices and create it as a DRAFT revaluation document (nothing is posted)"),
                new PermissionDef(P_SIMULATE, "Ask Finance whether a movement type posts for a material (account determination check, nothing is posted)"));
    }

    /** Header field of vendor invoices: the goods receipt an evaluated receipt settlement draft was made from (MM-081). */
    public static Field ivErsField() { return new Field("ersSource", "Goods receipt this draft was made from by evaluated receipt settlement (set by the system)", Type.TEXT, false); }

    /** Line field of service entry sheets (MM-050). */
    public static Field sesServiceField() { return Field.ref("service", "Service from the service master (needed while mm.w4.service_master is on)", false, SERVICE_MASTER); }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, MATERIAL_EXT, "Material master extension (MM-001): the code is the material number. Material group, division, weights, volume, GTIN, old material number and the HSN or SAC code, kept beside the platform material record. The GTIN is checked (digits, length 8, 12, 13 or 14, check digit, unique) while mm.w4.material_ext is on. None ship",
                        List.of(new Field("hsnSac", "HSN or SAC code (as the company uses it; digits only)", Type.TEXT, false), new Field("materialGroup", "Material group", Type.TEXT, false), new Field("division", "Division", Type.TEXT, false),
                                new Field("grossWeightG", "Gross weight, grams", Type.NUMBER, false), new Field("netWeightG", "Net weight, grams", Type.NUMBER, false), new Field("volumeMl", "Volume, millilitres", Type.NUMBER, false),
                                new Field("gtin", "GTIN / EAN", Type.TEXT, false), new Field("oldNumber", "Old material number", Type.TEXT, false), new Field("longText", "Long text", Type.TEXTAREA, false)), "materialext"),
                new RefKind(MODULE, SERVICE_MASTER, "Service master (MM-050): the services a service entry sheet may accept, with unit and the most that one sheet may enter. Used while mm.w4.service_master is on. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("uom", "Unit (a PO line of another unit is refused; blank = any)", Type.UOM, false), new Field("maxQtyPerSheet", "Most that one sheet may enter (blank = no limit)", Type.QTY, false),
                                new Field("category", "Service category (text)", Type.TEXT, false)), "servicemaster"),
                new RefKind(MODULE, ERS_VENDOR, "Vendors in evaluated receipt settlement (MM-081): the code is the vendor number; the vendor agreed that we settle from our own goods receipt. A DRAFT invoice is made, the invoice verification posts it. None ship",
                        List.of(new Field("agreement", "Agreement reference (text)", Type.TEXT, false)), "ersvendor"),
                new RefKind(MODULE, REVAL_BASIS, "Revaluation reference price (MM-069): the code is the material number; the price per unit (net realisable value, replacement price) the owner sets for the period-end proposal. None ship",
                        List.of(new Field("referencePrice", "Reference price per unit, minor units", Type.MONEY, true), Field.enumOf("mode", "LOWER_OF proposes only a write-down; MARKET also a write-up", true, REVAL_MODES)), "revalbasis"));
    }
}
