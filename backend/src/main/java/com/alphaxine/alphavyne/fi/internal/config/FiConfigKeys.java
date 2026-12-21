package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiTds;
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
    public static final String TREASURY_COMMITMENTS = "fi.treasury.include_commitments";
    public static final String MAKER_CHECKER = "fi.journal.maker_checker";
    public static final String ALLOW_UNSIGNED_RATES = "fi.asset.allow_unsigned_rates";
    public static final String GO_LIVE_GATE = "fi.migration.go_live_gate";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(ALLOW_UNSIGNED_RATES, ConfigKeySpec.ValueType.BOOLEAN,
                "Fixed assets (A-13): allow a depreciation run and the ASSET_OPENING importer to use an asset-class row whose sign-off (name, membership number, date) is blank. Default FALSE: the table is refused until the CA signs it. Only a dev or demo environment may set it true.", false),
                new ConfigKeySpec(GO_LIVE_GATE, ConfigKeySpec.ValueType.BOOLEAN,
                "Data migration go-live gate (A-812), per company code or for all: when on, no posting is accepted in a company code until its opening-balance reconciliation run is signed off (a run with differences needs a written explanation and a second signer with fi.migration_recon.signoff_difference). Off by default in dev and demo; a non-dev profile refuses to start with it off.", false),
                new ConfigKeySpec(DEPRECIATION_START, ConfigKeySpec.ValueType.STRING,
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
                new ConfigKeySpec(TREASURY_COMMITMENTS, ConfigKeySpec.ValueType.BOOLEAN,
                        "Treasury cash forecast: also forecast open commitments that are not vendor items yet (released purchase orders, at delivery date plus the payable terms). Read-only: nothing is posted. On by default; switch off to forecast from open customer and vendor items only.", true),
                new ConfigKeySpec(MAKER_CHECKER, ConfigKeySpec.ValueType.BOOLEAN,
                        "Maker-checker for manual postings: when on, a company's manual journal posting and reversal go through a parked journal that a second person posts; the direct posting endpoints are refused. Off by default (the parked journal can always be used).", "false"),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_ENGINE, ConfigKeySpec.ValueType.BOOLEAN,
                        "Tax engine (set per company code or for all): when on, a billing, credit memo or vendor invoice line that names a tax code gets its tax calculated from the configured tax rules; with no valid rule the document is refused. When off (default) the tax amount is typed by the user as before and a line may not name a tax code. No rate ships with the product (approvals A-03, A-04, A-15, A-17).", false),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_ROUNDING, ConfigKeySpec.ValueType.STRING,
                        "Tax engine: rounding of each tax component of each line to whole minor units: HALF_UP, HALF_EVEN, UP or DOWN. An arithmetic default, NOT a statutory rule: the tax reviewer must confirm it and whether rounding is per line or per document (approval A-700).", "HALF_UP"),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_TRANSMISSION, ConfigKeySpec.ValueType.BOOLEAN,
                        "Tax service requests: offer a recorded request (e-invoice, e-way bill, return filing) to the installed adapter. Off by default (default-deny); the shipped adapters are stubs that transmit nothing and open no connection either way (approvals A-03, A-17, A-700).", false),
                new ConfigKeySpec(FiTds.CFG_ENABLED, ConfigKeySpec.ValueType.BOOLEAN,
                        "TDS (set per company code or for all): when on, a customer receipt that is short by the amount a withholding deduction accounts for clears the invoice and books the deduction as a receivable from the government; with no signed TDS code nothing happens. Off by default: the ledger is then exactly as without the feature. No rate ships; the signed table is reference data (kind TDSCODE).", false),
                new ConfigKeySpec(FiTds.CFG_PAYABLE_ENABLED, ConfigKeySpec.ValueType.BOOLEAN,
                        "TDS payable (set per company code or for all): when on, a payment run withholds tax from a vendor payment that crosses the threshold of the vendor's TDS code (Dr payable gross, Cr bank net, Cr TDS payable), "
                                + "keeps the challan register and can be reversed. Off by default: payment runs behave exactly as before. Independent of fi.tds.enabled (the receivable side).", false),
                new ConfigKeySpec(FiTds.CFG_BASE_EXCLUDES_TAX, ConfigKeySpec.ValueType.BOOLEAN,
                        "TDS: for a code whose base rule is EX_GST, exclude the tax shown separately on the invoice from the base. When the split of an invoice is unknown the deduction is refused, not guessed.", true),
                new ConfigKeySpec(FiTds.CFG_TOL_MINOR, ConfigKeySpec.ValueType.NUMBER,
                        "TDS: absolute tolerance (minor units) between the actual short payment and the expected deduction; the greater of this and the relative tolerance applies. Outside it nothing is written off and an exception is raised.", 100L),
                new ConfigKeySpec(FiTds.CFG_TOL_BP, ConfigKeySpec.ValueType.NUMBER,
                        "TDS: relative tolerance in basis points of the invoice residual (the greater of the two tolerances applies).", 10L),
                new ConfigKeySpec(FiTds.CFG_HIGHER_RATE_NO_PAN_BP, ConfigKeySpec.ValueType.NUMBER,
                        "TDS payable: the rate in basis points withheld when the payee has no valid PAN on the vendor master (format and holder letter checked; a PAN that fails the check counts as absent). The payment is NOT refused and the run is not blocked: the vendor is paid net of the withholding and Finance gets an exception to chase the PAN. Configuration row with the value 2000 (20%), s.397(2), signed by the CA on 2026-12-08 (A-720); if the row is cleared the engine refuses instead of using the normal rate.", 2000L),
                new ConfigKeySpec(FiTds.CFG_AUTO_WRITEOFF, ConfigKeySpec.ValueType.BOOLEAN,
                        "MUST STAY FALSE. Automatic write-off of a short payment is not supported; if this is switched on, TDS handling and write-offs refuse to run until it is switched off again.", false),
                new ConfigKeySpec(FiTds.CFG_RECON_TOLERANCE, ConfigKeySpec.ValueType.NUMBER,
                        "TDS Form 26AS reconciliation: the largest difference (minor units) between a deduction and an imported 26AS row that still counts as a match. 0 = exact.", 0L),
                new ConfigKeySpec(FiTds.CFG_ROUND_TO_MINOR, ConfigKeySpec.ValueType.NUMBER,
                        "TDS: round each computed deduction to a multiple of this many minor units (half up). 1 = to the minor unit. Whether the deduction is rounded to whole major units is a rule for the chartered accountant to set (approval A-721).", 1L),
                new ConfigKeySpec(FiTds.CFG_TAX_YEAR_START_MONTH, ConfigKeySpec.ValueType.NUMBER,
                        "Month number (1-12) in which a tax year starts. Tax years and quarters are labelled from it (for example 2026-27, Q1). The default is the specification's definition of the tax year.", 4L),
                new ConfigKeySpec(FiTds.CFG_PERIOD_LABEL, ConfigKeySpec.ValueType.STRING,
                        "How business periods are labelled in tax reports: tax_year (the 1 April - 31 March tax year of the specification). Replaces FY / AY labels in the TDS screens.", "tax_year"),
                new ConfigKeySpec(com.alphaxine.alphavyne.fi.api.FiTax.CFG_RECON_TOLERANCE, ConfigKeySpec.ValueType.NUMBER,
                        "Inbound tax document reconciliation: the largest difference (minor units) between the captured net or tax amount and the booked one that still counts as matching. 0 = exact.", 0L));
    }
}
