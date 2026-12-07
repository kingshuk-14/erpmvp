package com.alphaxine.alphavyne.fi.api;

/** E-invoice registration (IRP through a GSP): provider SPI for kind {@link FiTax#KIND_EINVOICE}. See {@link TaxProvider}. */
public interface EInvoiceProvider extends TaxProvider {
    @Override default String kind() { return FiTax.KIND_EINVOICE; }
}
