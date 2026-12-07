package com.alphaxine.alphavyne.platform.masterdata.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/** Exchange-rate lookup for other modules. */
public interface ExchangeRates {
    String STANDARD = "M";

    /**
     * The rate that converts 1 unit of {@code from} into {@code to} on {@code on}: the stored direct rate if there is one,
     * otherwise the inverse of a stored reverse rate (1 / rate, 12 decimals, HALF_EVEN). Same currency = 1. Empty if none.
     */
    Optional<BigDecimal> rate(String from, String to, String rateType, LocalDate on);
}
