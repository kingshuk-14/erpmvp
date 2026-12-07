package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Calendar hand-off of interviews (HCM-007): an iCalendar (RFC 5545) invitation any calendar program can import, so the interviewer and the hiring team put the slot in their own
 * calendar without a connection to a calendar service. The time is a floating local time (no zone is assumed); a live free/busy exchange with a calendar provider is not built.
 */
@Service
public class InterviewCalendar {
    private final HcmCore core;

    public InterviewCalendar(HcmCore core) { this.core = core; }

    private static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n"); }

    /** @return filename, media type and content of the invitation. */
    public Map<String, Object> ics(String interview) {
        Doc i = core.store().find("INTERVIEW", interview).orElseThrow(() -> new PlatformException.NotFound("Interview " + interview + " not found."));
        if ("CANCELLED".equals(i.status())) throw new PlatformException.Conflict("Interview " + interview + " is cancelled.");
        Doc app = core.store().find("APPLICATION", Data.str(i.data(), "application")).orElseThrow();
        Doc cand = core.store().find("CANDIDATE", Data.str(app.data(), "candidate")).orElseThrow();
        Doc who = core.employee(Data.str(i.data(), "interviewer"));
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
        LocalDate day = LocalDate.parse(Data.str(i.data(), "scheduledDate"));
        LocalTime start = LocalTime.parse(Data.str(i.data(), "startTime"));
        java.time.LocalDateTime from = day.atTime(start), to = from.plusMinutes(Data.lng(i.data(), "durationMinutes"));
        String summary = "Interview " + Data.str(i.data(), "round") + ": " + Data.str(cand.data(), "name");
        String desc = "Application " + app.number() + ", interviewer " + Data.str(who.data(), "name") + ", mode " + Data.str(i.data(), "mode") + ". The scorecard is filled in after the interview.";
        String body = String.join("\r\n", "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//AlphaVyne//HCM//EN", "CALSCALE:GREGORIAN", "METHOD:PUBLISH", "BEGIN:VEVENT", "UID:" + i.number() + "@alphavyne",
                "DTSTAMP:" + java.time.LocalDateTime.now(core.clock()).format(f) + "Z", "DTSTART:" + from.format(f), "DTEND:" + to.format(f), "SUMMARY:" + esc(summary), "DESCRIPTION:" + esc(desc),
                "LOCATION:" + esc(Data.str(i.data(), "location")), "STATUS:CONFIRMED", "END:VEVENT", "END:VCALENDAR") + "\r\n";
        return Data.mapOf("filename", i.number() + ".ics", "mediaType", "text/calendar", "content", body);
    }
}
