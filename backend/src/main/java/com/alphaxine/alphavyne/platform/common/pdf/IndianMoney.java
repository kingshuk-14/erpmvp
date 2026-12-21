package com.alphaxine.alphavyne.platform.common.pdf;

/**
 * Presentation of money for printed documents: Indian digit grouping (12,34,567.50) and the amount in words with lakh and crore. Pure formatting of integer minor units; no rate,
 * no tax, nothing statutory. The wording for the major and minor unit of INR is ordinary language; other currencies are written with their ISO code.
 */
public final class IndianMoney {
    private IndianMoney() {}

    private static final String[] ONES = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
    private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};

    /** 1234567.5 as minor units 123456750 with two decimals -> "12,34,567.50"; negative amounts get a leading minus. */
    public static String group(long minor, int decimals) {
        boolean neg = minor < 0;
        long a = Math.abs(minor);
        long pow = 1;
        for (int i = 0; i < decimals; i++) pow *= 10;
        String whole = Long.toString(a / pow);
        StringBuilder g = new StringBuilder();
        if (whole.length() <= 3) g.append(whole);
        else {
            String last3 = whole.substring(whole.length() - 3), rest = whole.substring(0, whole.length() - 3);
            StringBuilder r = new StringBuilder();
            for (int i = 0; i < rest.length(); i++) { if (i > 0 && (rest.length() - i) % 2 == 0) r.append(','); r.append(rest.charAt(i)); }
            g.append(r).append(',').append(last3);
        }
        if (decimals > 0) g.append('.').append(String.format("%0" + decimals + "d", a % pow));
        return (neg ? "-" : "") + g;
    }

    private static String below100(long n) { return n < 20 ? ONES[(int) n] : TENS[(int) (n / 10)] + (n % 10 == 0 ? "" : " " + ONES[(int) (n % 10)]); }

    private static String below1000(long n) {
        String h = n >= 100 ? ONES[(int) (n / 100)] + " Hundred" : "";
        long r = n % 100;
        return r == 0 ? h : h.isEmpty() ? below100(r) : h + " " + below100(r);
    }

    /** A whole number in Indian words: units, thousand, lakh, crore (crore repeats above 99 crore: "One Hundred Crore"). 0 gives "Zero". */
    public static String words(long n) {
        if (n == 0) return "Zero";
        if (n < 0) return "Minus " + words(-n);
        StringBuilder out = new StringBuilder();
        long crore = n / 10_000_000L, lakh = (n / 100_000L) % 100, thousand = (n / 1000L) % 100, rest = n % 1000;
        if (crore > 0) out.append(words(crore)).append(" Crore");
        if (lakh > 0) out.append(out.length() > 0 ? " " : "").append(below100(lakh)).append(" Lakh");
        if (thousand > 0) out.append(out.length() > 0 ? " " : "").append(below100(thousand)).append(" Thousand");
        if (rest > 0) out.append(out.length() > 0 ? " " : "").append(below1000(rest));
        return out.toString();
    }

    /**
     * "Rupees One Lakh Twenty Three Thousand Four Hundred Fifty Six and Fifty Paise Only" for INR; for another currency "USD One Thousand and 50/100 Only".
     * @param minor amount in minor units; @param decimals minor-unit exponent of the currency (2 for INR and USD)
     */
    public static String inWords(long minor, String currency, int decimals) {
        long pow = 1;
        for (int i = 0; i < decimals; i++) pow *= 10;
        long major = Math.abs(minor) / pow, frac = Math.abs(minor) % pow;
        String sign = minor < 0 ? "Minus " : "";
        if ("INR".equals(currency) && decimals == 2) {
            return sign + "Rupees " + words(major) + (frac > 0 ? " and " + words(frac) + " Paise" : "") + " Only";
        }
        return sign + currency + " " + words(major) + (frac > 0 ? " and " + String.format("%0" + decimals + "d", frac) + "/" + pow : "") + " Only";
    }
}
