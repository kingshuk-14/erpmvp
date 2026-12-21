package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.api.ScheduledReportSource;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Reports as CSV files and their distribution on a schedule (FI-140, CO-064). The reports come from {@link ScheduledReportSource}s that Finance and Controlling publish; a schedule is the reference kind
 * REPORT_SCHEDULE. The unattended run mails only inside the configured internal domains (the mail channel refuses anything else), sends each schedule once per company, report and month (idempotency key), and
 * never changes data. With fi.reports.schedule_enabled off, or mail off, it does nothing.
 */
@Service
public class ScheduledReportService {
    private final List<ScheduledReportSource> sources;
    private final RecordStores stores;
    private final ConfigApi config;
    private final MailApi mail;

    public ScheduledReportService(List<ScheduledReportSource> sources, RecordStores stores, ConfigApi config, MailApi mail) { this.sources = sources == null ? List.of() : sources; this.stores = stores; this.config = config; this.mail = mail; }

    public List<Map<String, Object>> catalogue() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ScheduledReportSource s : sources) out.add(Data.mapOf("id", s.id(), "title", s.title()));
        out.sort((a, b) -> String.valueOf(a.get("id")).compareTo(String.valueOf(b.get("id"))));
        return out;
    }

    public boolean known(String id) { return id != null && sources.stream().anyMatch(s -> s.id().equals(id.trim().toUpperCase())); }

    public ScheduledReportSource.Output render(String id, String company, YearMonth period) {
        ScheduledReportSource s = sources.stream().filter(x -> x.id().equals(id == null ? "" : id.trim().toUpperCase())).findFirst().orElseThrow(() -> new PlatformException.NotFound("There is no report " + id + "."));
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (period == null) throw new PlatformException.Invalid("Give the month as YYYY-MM.");
        return s.render(company, period);
    }

    /**
     * One pass for {@code today}: every active schedule of a company that has the switch on, whose day of the month has been reached, is sent for the previous month unless that month was already sent. Returns one
     * line per schedule for the log and the tests.
     */
    public List<String> runDue(LocalDate today) {
        List<String> out = new ArrayList<>();
        RecordStore fi = stores.of("fi");
        for (Doc sch : fi.list(RecordStore.Query.of("ref." + FiW1.REPORT_SCHEDULE).status("ACTIVE").limit(2000))) {
            String company = Data.str(sch.data(), "companyCode"), report = Data.str(sch.data(), "report");
            if (company == null || !config.bool(FiW1.CFG_REPORT_SCHEDULE, company)) continue;
            if (today.getDayOfMonth() < Data.lng(sch.data(), "dayOfMonth")) continue;
            YearMonth period = YearMonth.from(today).minusMonths(1);
            String label = sch.number() + " " + report + " " + period;
            try {
                if (!mail.enabled()) { out.add(label + ": mail is switched off (mail.enabled), nothing sent"); continue; }
                ScheduledReportSource.Output o = render(report, company, period);
                List<String> to = new ArrayList<>();
                for (String a : Data.str(sch.data(), "recipients").split("[,;\\s]+")) if (!a.isBlank()) to.add(a.trim());
                MailRequest req = new MailRequest("FI_REPORT", to, o.fileName() + " (" + period + ")", "The report " + report + " for company code " + company + ", month " + period + ", is attached as CSV. It was produced by the scheduled report " + sch.number() + ".",
                        "REPORT_SCHEDULE", sch.number(), "system", MailRequest.Origin.INTERNAL_JOB, new MailRequest.Attachment(o.fileName(), o.contentType(), o.content()), "REPORT|" + sch.number() + "|" + company + "|" + report + "|" + period);
                MailResult r = mail.send(req);
                out.add(label + ": " + r.status() + (r.transmitted() || r.detail() == null || r.detail().isBlank() ? "" : " (" + r.detail() + ")"));
            } catch (RuntimeException e) { out.add(label + ": FAILED " + e.getMessage()); }
        }
        return out;
    }

    /** The CSV text quoted for a cell: quotes doubled, and a leading formula character neutralised so a spreadsheet does not run it. */
    public static String cell(Object o) {
        String s = o == null ? "" : String.valueOf(o);
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 && !s.matches("-?\\d+(\\.\\d+)?")) s = "'" + s;
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    public static Map<String, Object> asFile(ScheduledReportSource.Output o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("filename", o.fileName()); m.put("mediaType", o.contentType()); m.put("content", new String(o.content(), java.nio.charset.StandardCharsets.UTF_8));
        return m;
    }
}
