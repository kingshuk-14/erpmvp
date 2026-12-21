package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.VendorPayables;
import java.util.List;
import org.springframework.stereotype.Component;

/** Fail-closed default of {@link VendorPayables}: no open-item data until Finance supplies an implementation. */
@Component
public class UnavailableVendorPayables implements VendorPayables {
    @Override public boolean available() { return false; }
    @Override public List<OpenItem> openItems(String company) { return List.of(); }
}
