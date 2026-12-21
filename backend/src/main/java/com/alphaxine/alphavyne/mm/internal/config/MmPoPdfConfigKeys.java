package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** The printed purchase order (WP-09, A-410): off by default; everything printed comes from these settings (per company code). */
@Component
public class MmPoPdfConfigKeys implements ConfigKeyProvider {
    public static final String ENABLED = "mm.po_pdf_enabled", NAME = "mm.po_pdf.company_name", ADDRESS = "mm.po_pdf.company_address", GSTIN = "mm.po_pdf.company_gstin", TITLE = "mm.po_pdf.title",
            TERMS = "mm.po_pdf.terms", SIGNATORY = "mm.po_pdf.signatory", FOOTER = "mm.po_pdf.footer", WATERMARK = "mm.po_pdf.not_a_tax_invoice";

    /** A-788: the outline of the standard terms, as approved by the Legal SME on 2026-12-08 (final wording for Legal review). */
    public static final String TERMS_DEFAULT = "1. Acceptance: acceptance of this order, by confirmation or by performance, is acceptance of the order and these terms.\n"
                        + "2. Price and taxes: price and taxes are as stated on this order; no other charge is payable unless agreed in writing.\n"
                        + "3. Delivery, risk and acceptance: delivery is to the place and by the date stated; risk passes on delivery and the goods or services are accepted only after inspection.\n"
                        + "4. Warranty and defect liability: the vendor warrants the goods and services and is liable for defects for 12 months from acceptance.\n"
                        + "5. Confidentiality and data protection: the vendor keeps our information confidential and processes any personal data only for this order and as the law requires.\n"
                        + "6. Intellectual property: intellectual property in the deliverables vests in us on payment.\n"
                        + "7. Termination: either party may terminate for material breach on 30 days' written notice if the breach is not cured.\n"
                        + "8. Anti-bribery and no-gift: the vendor offers no gift or improper advantage to our staff and complies with applicable anti-bribery law.\n"
                        + "9. Governing law and disputes: the law of India governs; the courts at Kolkata have jurisdiction; disputes are referred to arbitration at Kolkata.\n"
                        + "10. Order of precedence: this order and these terms prevail over any terms of the vendor.\n"
                        + "11. Liability: the liability of either party under this order is capped at 100% of the order value.";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "Purchase order PDF: allow the PDF of a released order to be downloaded and sent (off: the button and the endpoints are unavailable)", false),
                new ConfigKeySpec(NAME, ValueType.STRING, "Purchase order PDF: legal name printed in the letterhead (per company code)", ""),
                new ConfigKeySpec(ADDRESS, ValueType.STRING, "Purchase order PDF: address in the letterhead (lines separated by a line break)", ""),
                new ConfigKeySpec(GSTIN, ValueType.STRING, "Purchase order PDF: GSTIN of the buyer, printed in the letterhead", ""),
                new ConfigKeySpec(TITLE, ValueType.STRING, "Purchase order PDF: title of the document", "Purchase Order"),
                new ConfigKeySpec(TERMS, ValueType.STRING, "Purchase order PDF: standard terms and conditions printed under the totals (lines separated by a line break). Default: the standard terms approved in outline by the Legal SME 2026-12-08 (A-788); final wording for Legal review before the flag is switched on", TERMS_DEFAULT),
                new ConfigKeySpec(SIGNATORY, ValueType.STRING, "Purchase order PDF: text under the signature block, for example 'For Alphaxine Solutions Pvt Ltd'", "Authorised signatory"),
                new ConfigKeySpec(FOOTER, ValueType.STRING, "Purchase order PDF: footer line on every page", ""),
                new ConfigKeySpec(WATERMARK, ValueType.BOOLEAN, "Purchase order PDF: print 'NOT A TAX INVOICE' across every page (for an order that vendors may use as a proforma)", false));
    }
}
