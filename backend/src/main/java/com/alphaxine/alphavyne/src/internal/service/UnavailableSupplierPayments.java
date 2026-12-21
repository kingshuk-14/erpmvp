package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.src.api.SupplierPayments;
import java.util.List;
import org.springframework.stereotype.Component;

/** Fail-closed default of {@link SupplierPayments}: no payment data until Finance supplies an implementation. */
@Component
public class UnavailableSupplierPayments implements SupplierPayments {
    @Override public boolean available() { return false; }
    @Override public List<Payment> forVendor(String vendor) { return List.of(); }
}
