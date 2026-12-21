package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** The printed invoice (WP-10, A-17): off by default; everything printed comes from these settings (per company code), nothing statutory is built into the code. */
@Component
public class SdInvoiceConfigKeys implements ConfigKeyProvider {
    public static final String ENABLED = "a17.invoice_pdf_enabled", SUPPLIER_NAME = "a17.invoice.supplier_name", SUPPLIER_ADDRESS = "a17.invoice.supplier_address",
            SUPPLIER_GSTIN = "a17.invoice.supplier_gstin", SUPPLIER_STATE = "a17.invoice.supplier_state_code", TITLE = "a17.invoice.title", EXPORT_TEXT = "a17.invoice.export_lut_text",
            REVERSE_TEXT = "a17.invoice.reverse_charge_text", FOOTER = "a17.invoice.footer", SIGNATORY = "a17.invoice.signatory", TERMS = "a17.invoice.terms";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Invoice print: allow the PDF of a posted billing document to be downloaded (off: the button and the endpoint are unavailable)", false),
                new ConfigKeySpec(SUPPLIER_NAME, ValueType.STRING, "Invoice print: legal name of the supplier printed at the top (per company code)", ""),
                new ConfigKeySpec(SUPPLIER_ADDRESS, ValueType.STRING, "Invoice print: address of the supplier (lines separated by a line break)", ""),
                new ConfigKeySpec(SUPPLIER_GSTIN, ValueType.STRING, "Invoice print: GSTIN of the supplier", ""),
                new ConfigKeySpec(SUPPLIER_STATE, ValueType.STRING, "Invoice print: two-digit state code of the supplier, used only to tell whether the entered layout fits the entered place of supply", ""),
                new ConfigKeySpec(TITLE, ValueType.STRING, "Invoice print: title of the document (wording approved by the Tax Adviser SME 2026-12-08)", "Tax Invoice"),
                new ConfigKeySpec(EXPORT_TEXT, ValueType.STRING, "Invoice print: sentence printed on an export supply, followed by the LUT reference (wording approved by the Tax Adviser SME 2026-12-08)", "Supply meant for export under LUT - not for payment of IGST"),
                new ConfigKeySpec(REVERSE_TEXT, ValueType.STRING, "Invoice print: sentence printed when the tax is payable on reverse charge (wording approved by the Tax Adviser SME 2026-12-08)", "Tax is payable on reverse charge basis by the recipient"),
                new ConfigKeySpec(TERMS, ValueType.STRING, "Invoice print: terms and conditions printed under the totals", ""),
                new ConfigKeySpec(SIGNATORY, ValueType.STRING, "Invoice print: text above the signature space, for example 'For Alphaxine Solutions Pvt Ltd - Authorised signatory'", "Authorised signatory"),
                new ConfigKeySpec(FOOTER, ValueType.STRING, "Invoice print: additional footer line on every page, printed after the fixed GSTIN disclaimer (which is always printed and cannot be switched off)", ""));
    }
}
