package com.alphaxine.alphavyne.fi.internal.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Lease liability arithmetic (Ind AS 116), integer minor units. The discount rate is an input (an annual nominal rate in basis points from configuration); nothing is built in. The present value and every
 * period's interest are rounded DOWN to the minor unit and the last period's interest is the difference that closes the liability exactly, so the schedule always ends at zero and no interest is negative.
 */
public final class LeaseMath {
    private LeaseMath() {}

    public record Row(int no, LocalDate periodStart, LocalDate paymentDate, long opening, long interest, long payment, long closing) {}

    /** Payment of period k (0-based): the first payment raised by the yearly escalation for every full year since the start (each step rounded HALF_UP). */
    public static List<Long> payments(long first, long escalationBp, int periods, int monthsPerPeriod, int yearOffset) {
        List<Long> out = new ArrayList<>();
        long cur = first;
        int lastYear = 0;
        for (int k = 0; k < periods; k++) {
            int year = (k * monthsPerPeriod) / 12;
            while (lastYear < year) { cur = BigDecimal.valueOf(cur).multiply(BigDecimal.valueOf(10_000 + escalationBp)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact(); lastYear++; }
            out.add(cur);
        }
        return out;
    }

    static BigDecimal periodRate(long annualBp, int monthsPerPeriod) {
        return BigDecimal.valueOf(annualBp).multiply(BigDecimal.valueOf(monthsPerPeriod)).divide(BigDecimal.valueOf(120_000L), 14, RoundingMode.HALF_UP);
    }

    /** Present value of the payments at the start of the first period (rounded down). */
    public static long presentValue(List<Long> payments, long annualBp, int monthsPerPeriod, boolean advance) {
        BigDecimal r = periodRate(annualBp, monthsPerPeriod), one = BigDecimal.ONE.add(r), pv = BigDecimal.ZERO;
        for (int k = 0; k < payments.size(); k++) {
            int exp = advance ? k : k + 1;
            pv = pv.add(BigDecimal.valueOf(payments.get(k)).divide(one.pow(exp, MathContext.DECIMAL128), 14, RoundingMode.HALF_UP));
        }
        return pv.setScale(0, RoundingMode.FLOOR).longValueExact();
    }

    /** The amortisation of {@code opening} over the payments; numbering starts at {@code firstNo}. */
    public static List<Row> schedule(LocalDate firstPeriodStart, int firstNo, long opening, List<Long> payments, long annualBp, int monthsPerPeriod, boolean advance) {
        BigDecimal r = periodRate(annualBp, monthsPerPeriod);
        List<Row> rows = new ArrayList<>();
        long liability = opening;
        int n = payments.size();
        for (int k = 0; k < n; k++) {
            LocalDate start = firstPeriodStart.plusMonths((long) k * monthsPerPeriod);
            LocalDate pay = advance ? start : start.plusMonths(monthsPerPeriod);
            long p = payments.get(k), interest, closing;
            if (advance) {
                long after = liability - p;
                if (k == n - 1) { interest = p - liability; closing = 0; }
                else { interest = floorMul(after, r); closing = after + interest; }
            } else {
                if (k == n - 1) { interest = p - liability; closing = 0; }
                else { interest = floorMul(liability, r); closing = liability + interest - p; }
            }
            rows.add(new Row(firstNo + k, start, pay, liability, Math.max(interest, 0), p, closing));
            liability = closing;
        }
        return rows;
    }

    private static long floorMul(long amount, BigDecimal r) { return amount <= 0 ? 0 : BigDecimal.valueOf(amount).multiply(r).setScale(0, RoundingMode.FLOOR).longValueExact(); }
}
