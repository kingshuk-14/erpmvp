package com.alphaxine.alphavyne.fi.internal.service;

/**
 * Data-migration go-live gate (A-812): no posting is accepted in a company code until its opening-balance reconciliation run is signed off.
 * {@link #require} throws (fail closed) when the gate is on for the company and no usable sign-off exists. Opening and migration documents are exempt (see LedgerService):
 * they are how the opening position gets loaded in the first place.
 */
public interface GoLiveGate {
    GoLiveGate OPEN = companyCode -> { };

    void require(String companyCode);
}
