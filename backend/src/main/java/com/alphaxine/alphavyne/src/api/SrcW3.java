package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave W3 Sourcing: revision and alternative bids (SRC-006), the exact award optimiser (SRC-011), dependencies between sourcing tasks (SRC-002) and supplier-initiated change requests with approval (SRC-023). Each switch defaults to off.
 */
public final class SrcW3 {
    private SrcW3() {}

    public static final String SUPPLIER_CHANGE = "SUPPLIER_CHANGE";
    public static final String[] CHANGE_KINDS = {"PROFILE", "CONTACT", "BANK", "TAX"};
    public static final String CFG_REVISIONS = "src.w3.bid_revisions", CFG_ALTERNATIVES = "src.w3.bid_alternatives", CFG_TASK_DEPS = "src.w3.task_dependencies", CFG_CHANGES = "src.w3.supplier_changes", CFG_BANK_CALLBACK = "src.w3.bank_callback_required", CFG_EXACT_MAX = "src.w3.exact_max_suppliers", CFG_TECH_MASK = "src.w3.technical_masking", CFG_CHANGE_APPLY = "src.w3.supplier_changes_apply", CFG_FILES = "src.w3.bid_files";
    public static final String P_OPTIMISE_EXACT = "src.award.optimise_exact";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_OPTIMISE_EXACT, "Run the exact award optimiser (the cheapest split of an event within the supplier limits)")); }

    /** Fields added to the bid: the bid this one revises, the main bid it is an alternative to, a label and the revision number (set by the system). */
    public static List<Field> bidFields() {
        return List.of(Field.doc("revisionOf", "Bid this one revises; submitting it withdraws the earlier bid (SRC-006)", false, SrcDocTypes.BID), Field.doc("alternativeOf", "Main bid of the same supplier this is an alternative offer to (SRC-006)", false, SrcDocTypes.BID),
                new Field("alternativeLabel", "What the alternative offers (for example 'ready-made, 6 weeks')", Type.TEXT, false), new Field("revision", "Revision number (set by the system)", Type.NUMBER, false), new Field("supersededBy", "Revised by this bid (set by the system)", Type.TEXT, false));
    }

    public static Field taskDependsOn() { return new Field("dependsOn", "Tasks that must be done first, task numbers separated by commas (SRC-002)", Type.TEXT, false); }

    public static List<DocType> docTypes() {
        DocType change = DocType.of(SrcDocTypes.MODULE, SUPPLIER_CHANGE, "Supplier change request (profile, contact, bank, tax data)").prefix("SCR").statuses("DRAFT", "SUBMITTED", "APPROVED", "REJECTED", "CANCELLED").initial("DRAFT").editable("DRAFT").company(null).currency(null).date(null).partner("vendor", "VENDOR").optionalLines()
                .field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(Field.enumOf("changeKind", "What changes", true, CHANGE_KINDS)).field(new Field("fieldName", "Field (for example account number, address)", Type.TEXT, true)).field(new Field("currentValue", "Current value (as the supplier knows it)", Type.TEXT, false))
                .field(new Field("proposedValue", "Proposed value", Type.TEXT, true)).field(new Field("reason", "Reason", Type.TEXT, false)).field(new Field("requestedBy", "Requested by (user name; the supplier's portal login or a buyer)", Type.TEXT, false))
                .field(new Field("callbackBy", "Verified by call-back to the number on file, by (set by the system)", Type.TEXT, false)).field(new Field("decidedBy", "Decided by (set by the system)", Type.TEXT, false)).field(new Field("applied", "Applied to the master data (set by a person when done)", Type.BOOL, false))
                .transition(new Transition("submit", "Submit", List.of("DRAFT"), "SUBMITTED", "src.supplier_change.submit")).transition(new Transition("callback", "Record the call-back verification", List.of("SUBMITTED"), "SUBMITTED", "src.supplier_change.verify"))
                .transition(new Transition("approve", "Approve (a different person from the requester)", List.of("SUBMITTED"), "APPROVED", "src.supplier_change.approve"))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", "src.supplier_change.approve", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED"), "CANCELLED", "src.supplier_change.submit")).build();
        return List.of(change);
    }
}
