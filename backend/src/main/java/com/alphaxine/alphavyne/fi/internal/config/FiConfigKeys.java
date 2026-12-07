package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class FiConfigKeys implements ConfigKeyProvider {
    public static final String DEPRECIATION_START = "fi.asset.depreciation_start";
    public static final String PAYMENT_TERMS_DAYS = "fi.ap.payment_terms_days";
    public static final String AR_TERMS_DAYS = "fi.ar.payment_terms_days";

    public static final String MIN_PAYMENT = "fi.ap.min_payment_amount";
    public static final String AR_AUTO_APPLY = "fi.ar.auto_apply";
    public static final String BANK_MATCH_DAYS = "fi.bank.match_days";
    public static final String MAKER_CHECKER = "fi.journal.maker_checker";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(DEPRECIATION_START, ConfigKeySpec.ValueType.STRING,
                "First month of depreciation: ACQUISITION_MONTH (full month of acquisition) or NEXT_MONTH. Company accounting policy.", "ACQUISITION_MONTH"),
                new ConfigKeySpec(PAYMENT_TERMS_DAYS, ConfigKeySpec.ValueType.NUMBER,
                        "Days from the invoice date to the due date of a vendor invoice in the payment run (one term for all vendors; per-vendor terms are not modelled yet).", "30"),
                new ConfigKeySpec(AR_TERMS_DAYS, ConfigKeySpec.ValueType.NUMBER,
                        "Days from the invoice date to the due date of a customer invoice (dunning proposal; one term for all customers, per-customer terms are not modelled yet).", "30"),
                new ConfigKeySpec(MIN_PAYMENT, ConfigKeySpec.ValueType.NUMBER,
                        "Payment run: a vendor whose net payable is below this amount (minor units) is left out of the proposal with a reason. 0 = no minimum.", "0"),
                new ConfigKeySpec(AR_AUTO_APPLY, ConfigKeySpec.ValueType.BOOLEAN,
                        "Allow a posted customer receipt to be applied without review when one high-confidence rule-based proposal (exact amount or the invoice number named in the remittance text) covers exactly the unapplied amount. Off by default.", "false"),
                new ConfigKeySpec(BANK_MATCH_DAYS, ConfigKeySpec.ValueType.NUMBER,
                        "Bank reconciliation: how many days a statement line may differ from the posting date of a receipt or payment and still be matched automatically by amount.", "7"),
                new ConfigKeySpec(MAKER_CHECKER, ConfigKeySpec.ValueType.BOOLEAN,
                        "Maker-checker for manual postings: when on, a company's manual journal posting and reversal go through a parked journal that a second person posts; the direct posting endpoints are refused. Off by default (the parked journal can always be used).", "false"),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_ENGINE, ConfigKeySpec.ValueType.BOOLEAN,
                        "Tax engine (set per company code or for all): when on, a billing, credit memo or vendor invoice line that names a tax code gets its tax calculated from the configured tax rules; with no valid rule the document is refused. When off (default) the tax amount is typed by the user as before and a line may not name a tax code. No rate ships with the product (approvals A-03, A-04, A-15, A-17).", false),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_ROUNDING, ConfigKeySpec.ValueType.STRING,
                        "Tax engine: rounding of each tax component of each line to whole minor units: HALF_UP, HALF_EVEN, UP or DOWN. An arithmetic default, NOT a statutory rule: the tax reviewer must confirm it and whether rounding is per line or per document (approval A-700).", "HALF_UP"),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_TRANSMISSION, ConfigKeySpec.ValueType.BOOLEAN,
                        "Tax service requests: offer a recorded request (e-invoice, e-way bill, return filing) to the installed adapter. Off by default (default-deny); the shipped adapters are stubs that transmit nothing and open no connection either way (approvals A-03, A-17, A-700).", false),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_RECON_TOLERANCE, ConfigKeySpec.ValueType.NUMBER,
                        "Inbound tax document reconciliation: the largest difference (minor units) between the captured net or tax amount and the booked one that still counts as matching. 0 = exact.", 0L));
    }
}
