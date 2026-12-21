package com.alphaxine.alphavyne.fi.internal.config;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave A2 payables switches and values (A-1302). Every feature is off by default; no statutory number ships (MSME days are 0 = unset). */
@Component
public class FiA2PayConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CFG_NONPO, ValueType.BOOLEAN, "Vendor invoice without purchase order (expense, rent, SaaS, professional fees): when on, the document can be created and posted (event AP_NONPO_INVOICE). Off by default: the ledger is as without the feature.", false),
                new ConfigKeySpec(CFG_NONPO_SEPARATE_POSTER, ValueType.BOOLEAN, "Non-PO invoice and vendor memo: the person who posts must not be the person who created the document. On inside the feature; set false only in a one-person company.", true),
                new ConfigKeySpec(CFG_NONPO_COST_OBJECT, ValueType.BOOLEAN, "Non-PO invoice and vendor memo: every line must name a cost centre or a project (ledger dimensions, used while fi.ledger.dimensions.enabled is on).", false),
                new ConfigKeySpec(CFG_MEMO, ValueType.BOOLEAN, "Vendor credit and debit memo without purchase order: when on, the document can be created and posted (events AP_NONPO_CREDIT and AP_NONPO_INVOICE). Off by default.", false),
                new ConfigKeySpec(CFG_BANK, ValueType.BOOLEAN, "Vendor bank master (VENDOR_BANK): when on, a manual vendor payment and the payment run need a verified, active bank record of the vendor that is not on hold. Off by default.", false),
                new ConfigKeySpec(CFG_BANK_FOUR_EYES, ValueType.BOOLEAN, "Vendor bank master: bank details change only through a change request that a second person applies (VENDOR_BANK_CHANGE). On inside the feature; a record created by import counts as unverified until a second person applies a change request for it.", true),
                new ConfigKeySpec(CFG_BANK_HOLD_DAYS, ValueType.NUMBER, "Vendor bank master: days after an applied bank-detail change during which the vendor is not paid. A company policy, not a statutory number. 0 = no hold.", 3L),
                new ConfigKeySpec(CFG_PAY, ValueType.BOOLEAN, "Manual vendor payment, payment on account and vendor advance (VENDOR_PAY): when on, the document can be created and posted. Off by default.", false),
                new ConfigKeySpec(CFG_MSME, ValueType.BOOLEAN, "MSME payment control: when on, the due date of an MSME vendor's invoice is capped at fi.ap.msme.max_days from the item date in the payment run and the ageing, and the MSME overdue report works. Off by default.", false),
                new ConfigKeySpec(CFG_MSME_DAYS, ValueType.NUMBER, "MSME payment control: the largest number of days from the item date to payment for an MSME vendor. NOT set by the product: the number of days and the date it counts from is the company's reading of the law (approval A-1356). 0 = unset, the control then does nothing.", 0L),
                new ConfigKeySpec(CFG_MSME_MODE, ValueType.STRING, "MSME payment control: WARN (a payment term longer than the limit is allowed and shown in the ageing) or BLOCK (such a term cannot be assigned to an MSME vendor).", "WARN"),
                new ConfigKeySpec(CFG_UDYAM_PATTERN, ValueType.STRING, "Regular expression the Udyam registration number of an MSME vendor must match. Empty = not checked (no pattern ships).", ""),
                new ConfigKeySpec(CFG_CLAIM, ValueType.BOOLEAN, "Employee expense claims: when on, a claim can be created, approved, booked and reimbursed. Off by default.", false),
                new ConfigKeySpec(CFG_CLAIM_MAX_AGE, ValueType.NUMBER, "Expense claims: a line older than this many days at submission is refused. 0 = no limit.", 0L),
                new ConfigKeySpec(CFG_FX, ValueType.BOOLEAN, "Foreign-currency vendor invoices and payments (non-PO invoice, manual payment, payment run): realised exchange differences post through the FX_REALISED account keys. Needs fi.ap.fxpayment.ca_signed as well. Off by default.", false),
                new ConfigKeySpec(CFG_FX_CA_SIGNED, ValueType.BOOLEAN, "Set true only after the chartered accountant has signed the foreign-currency payable accounts and the realised-difference rule (approvals A-02, A-782, A-1358). Foreign-currency payables stay refused while this is false.", false));
    }
}
