package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.PayablesApi;
import com.alphaxine.alphavyne.src.api.SrcW2;
import com.alphaxine.alphavyne.src.api.SupplierPayments;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Gives the supplier portal the payment status of a vendor's invoices (SRC-047) from Finance's vendor sub-ledger, through {@code fi.api.PayablesApi}. It sits in Materials because Materials is the module that
 * already depends on both Finance and Sourcing (Sourcing may import neither, Finance neither). Available only while the portal payment switch is on.
 */
@Component
public class FiSupplierPaymentsAdapter implements SupplierPayments {
    private final PayablesApi payables;
    private final ConfigApi config;

    public FiSupplierPaymentsAdapter(PayablesApi payables, ConfigApi config) { this.payables = payables; this.config = config; }

    @Override
    public boolean available() { return config.bool(SrcW2.CFG_PORTAL_PAYMENTS, null); }

    @Override
    public List<Payment> forVendor(String vendor) {
        if (!available()) throw new IllegalStateException("Payment status is not switched on.");
        if (vendor == null || vendor.isBlank()) return List.of();
        return payables.invoices(null, vendor, true).stream()
                .map(i -> new Payment(i.company(), i.reference(), i.currency(), i.amount(), i.open(), i.dueDate() == null ? null : i.dueDate().toString(), i.paidOn() == null ? null : i.paidOn().toString(), i.paymentRef())).toList();
    }
}
