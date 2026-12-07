package com.alphaxine.alphavyne.fi.api;

/** Tax return filing portal (for example GSTN through a GSP): provider SPI for kind {@link FiTax#KIND_RETURN_FILING}. See {@link TaxProvider}. */
public interface ReturnFilingProvider extends TaxProvider {
    @Override default String kind() { return FiTax.KIND_RETURN_FILING; }
}
