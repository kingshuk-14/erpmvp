package com.alphaxine.alphavyne.platform.common.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Minimal iCalendar (RFC 5545) writer for all-day events: escaping, CRLF line ends and 75-octet line folding. No third-party library. */
public final class Ics {
    private Ics() {}

    public record AllDay(String uid, LocalDate date, String summary, String description) {}

    /** An all-day event over several days; {@code last} is the last day included. */
    public record Span(String uid, LocalDate first, LocalDate last, String summary, String description, String location) {}

    /** A timed event in floating local time (no time zone is claimed: the viewer shows it at the same clock time). */
    public record Timed(String uid, LocalDateTime start, long minutes, String summary, String description, String location) {}

    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd"), STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

    static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n"); }

    /** Folds a content line at 75 octets (UTF-8), continuation lines start with one space. */
    static String fold(String line) {
        StringBuilder out = new StringBuilder();
        int octets = 0;
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            int n = new String(Character.toChars(cp)).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (octets + n > 75) { out.append("\r\n "); octets = 1; }
            out.appendCodePoint(cp);
            octets += n;
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    public static String calendar(String product, String name, List<AllDay> days, Instant stamp) {
        List<String> lines = new ArrayList<>(List.of("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//AlphaVyne//" + esc(product) + "//EN", "CALSCALE:GREGORIAN", "METHOD:PUBLISH", "X-WR-CALNAME:" + esc(name)));
        String st = STAMP.format(stamp.atOffset(ZoneOffset.UTC));
        for (AllDay d : days) {
            lines.add("BEGIN:VEVENT");
            lines.add("UID:" + d.uid());
            lines.add("DTSTAMP:" + st);
            lines.add("DTSTART;VALUE=DATE:" + DAY.format(d.date()));
            lines.add("DTEND;VALUE=DATE:" + DAY.format(d.date().plusDays(1)));
            lines.add("SUMMARY:" + esc(d.summary()));
            if (d.description() != null && !d.description().isBlank()) lines.add("DESCRIPTION:" + esc(d.description()));
            lines.add("TRANSP:TRANSPARENT");
            lines.add("END:VEVENT");
        }
        lines.add("END:VCALENDAR");
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(fold(l)).append("\r\n");
        return sb.toString();
    }

    /** Invitations and appointments (PLATFORM-119): multi-day all-day events and timed events in one file. Same escaping and folding as {@link #calendar}. Method PUBLISH: nothing is sent anywhere. */
    public static String events(String product, String name, List<Span> spans, List<Timed> timed, Instant stamp) {
        List<String> lines = new ArrayList<>(List.of("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//AlphaVyne//" + esc(product) + "//EN", "CALSCALE:GREGORIAN", "METHOD:PUBLISH", "X-WR-CALNAME:" + esc(name)));
        String st = STAMP.format(stamp.atOffset(ZoneOffset.UTC));
        for (Span d : spans) {
            if (d.last().isBefore(d.first())) throw new IllegalArgumentException("The last day is before the first day for " + d.uid());
            lines.addAll(List.of("BEGIN:VEVENT", "UID:" + d.uid(), "DTSTAMP:" + st, "DTSTART;VALUE=DATE:" + DAY.format(d.first()), "DTEND;VALUE=DATE:" + DAY.format(d.last().plusDays(1)), "SUMMARY:" + esc(d.summary())));
            if (d.description() != null && !d.description().isBlank()) lines.add("DESCRIPTION:" + esc(d.description()));
            if (d.location() != null && !d.location().isBlank()) lines.add("LOCATION:" + esc(d.location()));
            lines.addAll(List.of("TRANSP:TRANSPARENT", "END:VEVENT"));
        }
        for (Timed t : timed) {
            lines.addAll(List.of("BEGIN:VEVENT", "UID:" + t.uid(), "DTSTAMP:" + st, "DTSTART:" + LOCAL.format(t.start()), "DTEND:" + LOCAL.format(t.start().plusMinutes(Math.max(1, t.minutes()))), "SUMMARY:" + esc(t.summary())));
            if (t.description() != null && !t.description().isBlank()) lines.add("DESCRIPTION:" + esc(t.description()));
            if (t.location() != null && !t.location().isBlank()) lines.add("LOCATION:" + esc(t.location()));
            lines.addAll(List.of("STATUS:CONFIRMED", "END:VEVENT"));
        }
        lines.add("END:VCALENDAR");
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(fold(l)).append("\r\n");
        return sb.toString();
    }
}
