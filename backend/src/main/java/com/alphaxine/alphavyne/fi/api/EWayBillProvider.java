package com.alphaxine.alphavyne.fi.api;

/** E-way bill portal: provider SPI for kind {@link FiTax#KIND_EWAYBILL}. See {@link TaxProvider}. */
public interface EWayBillProvider extends TaxProvider {
    @Override default String kind() { return FiTax.KIND_EWAYBILL; }
}
