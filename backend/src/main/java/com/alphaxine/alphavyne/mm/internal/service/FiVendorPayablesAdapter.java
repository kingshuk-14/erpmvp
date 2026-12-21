package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.PayablesApi;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.mm.api.VendorPayables;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Gives Materials the open vendor invoices Finance holds (MM-084), through {@code fi.api.PayablesApi}. Materials may depend on Finance's api package; Finance does not know Materials. It reports itself available
 * only while the MSME tracking switch is on and a day count is set, so with the switches off the report keeps refusing (fail closed) rather than returning a list.
 */
@Component
public class FiVendorPayablesAdapter implements VendorPayables {
    private final PayablesApi payables;
    private final ConfigApi config;

    public FiVendorPayablesAdapter(PayablesApi payables, ConfigApi config) { this.payables = payables; this.config = config; }

    @Override
    public boolean available() { return config.bool(MmW2.CFG_MSME, null) && config.number(MmW2.CFG_MSME_DAYS, null) > 0; }

    @Override
    public List<OpenItem> openItems(String company) {
        if (!available()) throw new IllegalStateException("MSME payment tracking is not configured.");
        return payables.invoices(company, null, false).stream()
                .map(i -> new OpenItem(i.company(), i.vendor(), i.reference(), i.invoiceDate().toString(), i.dueDate() == null ? null : i.dueDate().toString(), i.currency(), i.open())).toList();
    }
}
