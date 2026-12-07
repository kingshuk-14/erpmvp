package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * File-based schedule exchange (PS-005): Microsoft Project XML, Primavera P6 XER and a P6 XML (PMXML) subset. No vendor SDK; the formats are read and written from their published structure.
 * What travels: activities (ID, name, duration, milestones), dependencies with type and lag, start-no-earlier-than and finish-no-later-than constraints, and the WBS element a MS Project task
 * carries in its Text1 field. What does not: calendars, resource assignments, costs, baselines, progress. Durations convert at hours-per-day working hours.
 * XML is parsed with DOCTYPE and external entities disabled, so an uploaded file cannot read local files or expand entities.
 */
public final class ScheduleExchange {
    private ScheduleExchange() {}

    public static final List<String> FORMATS = List.of("MSPXML", "P6XER", "P6XML");

    /** A working calendar as exchanged: days worked as MON..SUN names and holidays as dates. */
    public record CalendarData(String name, String workdays, List<String> holidays) {}

    /** A resource as exchanged: a code (the key in AlphaVyne configuration), a name and the units available per working day (null when the format carries none). */
    public record ResourceData(String code, String name, Long capacityPerDay) {}

    /** What travels beside the activities: the calendar, the resources behind the assignments. Activity lines carry resource, units and cost. */
    public record Extras(CalendarData calendar, List<ResourceData> resources) { public static final Extras NONE = new Extras(null, List.of()); }

    public record Imported(String name, List<Map<String, Object>> lines, List<String> warnings, Extras extras) {
        public Imported(String name, List<Map<String, Object>> lines, List<String> warnings) { this(name, lines, warnings, Extras.NONE); }
    }

    private static final String[] MSP_TYPES = {"FF", "FS", "SF", "SS"};

    public static Imported parse(String format, String content, int hoursPerDay) {
        if (content == null || content.isBlank()) throw new PlatformException.Invalid("The file is empty.");
        try {
            return switch (format == null ? "" : format) {
                case "MSPXML" -> parseMsp(content, hoursPerDay);
                case "P6XER" -> parseXer(content, hoursPerDay);
                case "P6XML" -> parsePmxml(content, hoursPerDay);
                default -> throw new PlatformException.Invalid("Format must be one of " + String.join(", ", FORMATS) + ".");
            };
        } catch (PlatformException e) { throw e; }
        catch (RuntimeException e) { throw new PlatformException.Invalid("The file could not be read as " + format + ": " + e.getMessage()); }
    }

    public static String export(String format, String name, List<Map<String, Object>> lines, int hoursPerDay) { return export(format, name, lines, hoursPerDay, Extras.NONE); }

    public static String export(String format, String name, List<Map<String, Object>> lines, int hoursPerDay, Extras extras) {
        Extras x = extras == null ? Extras.NONE : extras;
        return switch (format == null ? "" : format) {
            case "MSPXML" -> exportMsp(name, lines, hoursPerDay, x);
            case "P6XER" -> exportXer(name, lines, hoursPerDay, x);
            case "P6XML" -> exportPmxml(name, lines, hoursPerDay, x);
            default -> throw new PlatformException.Invalid("Format must be one of " + String.join(", ", FORMATS) + ".");
        };
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------------------------------

    private static String fmt(String type, int lag) { return type + (lag == 0 ? "" : (lag > 0 ? "+" : "") + lag); }

    private static Document xml(String content) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setXIncludeAware(false); f.setExpandEntityReferences(false);
            javax.xml.parsers.DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            return b.parse(new InputSource(new StringReader(content.trim())));
        } catch (Exception e) { throw new PlatformException.Invalid("The XML is not valid or uses a DOCTYPE, which is refused: " + String.valueOf(e.getMessage()).split("\n")[0]); }
    }

    private static String child(Element e, String name) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element c && c.getTagName().equals(name)) return c.getTextContent().trim();
        return null;
    }

    private static List<Element> children(Element e, String name) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element c && c.getTagName().equals(name)) out.add(c);
        return out;
    }

    private static Element first(Document d, String name) {
        NodeList l = d.getElementsByTagName(name);
        return l.getLength() == 0 ? null : (Element) l.item(0);
    }

    private static int days(double hours, int hpd) { return (int) Math.round(hours / hpd); }

    private static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }

    private static Map<String, Object> line(String id, String name, int duration, String preds, String wbs, String notBefore, String deadline) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id); m.put("name", name); m.put("duration", (long) duration);
        if (preds != null && !preds.isEmpty()) m.put("preds", preds);
        if (wbs != null && !wbs.isBlank()) m.put("wbs", wbs);
        if (notBefore != null) m.put("notBefore", notBefore);
        if (deadline != null) m.put("deadline", deadline);
        return m;
    }

    private static String date(String s) { return s == null || s.length() < 10 ? null : s.substring(0, 10); }

    private static final String[] DAY3 = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};

    /** Cost amounts travel in major units with two decimals; AlphaVyne keeps minor units (two-decimal currencies assumed, see DECISIONS). */
    private static long minor(String major) { return new java.math.BigDecimal(major.trim()).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact(); }

    private static String major(long minor) { return java.math.BigDecimal.valueOf(minor).movePointLeft(2).toPlainString(); }

    static String code(String name, String initials) {
        String base = initials != null && !initials.isBlank() ? initials : name == null ? "RES" : name;
        String c = base.trim().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]+", "-").replaceAll("^-|-$", "");
        return c.isEmpty() ? "RES" : c;
    }

    private static String workdays(List<String> names) { return String.join(",", names); }

    private static List<String> expand(String from, String to, List<String> warnings) {
        List<String> out = new ArrayList<>();
        java.time.LocalDate a = java.time.LocalDate.parse(from.substring(0, 10)), b = java.time.LocalDate.parse(to.substring(0, 10));
        if (java.time.temporal.ChronoUnit.DAYS.between(a, b) > 366) { warnings.add("A calendar exception longer than a year was cut at 366 days."); b = a.plusDays(366); }
        for (java.time.LocalDate d = a; !d.isAfter(b); d = d.plusDays(1)) out.add(d.toString());
        return out;
    }

    private static List<String> calendarLines(CalendarData c) { return c == null ? List.of() : List.of(c.name()); }

    // ---- Microsoft Project XML --------------------------------------------------------------------------------------------------------------

    private static Imported parseMsp(String content, int hpd) {
        Document doc = xml(content);
        Element root = doc.getDocumentElement();
        if (!"Project".equals(root.getTagName())) throw new PlatformException.Invalid("Not a Microsoft Project XML file (root element " + root.getTagName() + ").");
        String mpd = child(root, "MinutesPerDay");
        int minutesPerDay = mpd == null ? hpd * 60 : Integer.parseInt(mpd);
        Element tasks = first(doc, "Tasks");
        List<String> warnings = new ArrayList<>();
        Map<String, String> idByUid = new LinkedHashMap<>();
        List<Element> ts = tasks == null ? List.of() : children(tasks, "Task");
        for (Element t : ts) {
            String uid = child(t, "UID");
            if (uid == null || "0".equals(uid) || "1".equals(child(t, "Summary"))) continue;
            String code = child(t, "WBS");
            String id = code != null && !code.isBlank() && !idByUid.containsValue(code) ? code : "T" + uid;
            idByUid.put(uid, id);
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Element t : ts) {
            String uid = child(t, "UID");
            if (uid == null || !idByUid.containsKey(uid)) { if (uid != null && !"0".equals(uid)) warnings.add("Summary task " + uid + " (" + child(t, "Name") + ") skipped: summary tasks are WBS levels, not activities."); continue; }
            int dur = 0;
            String ds = child(t, "Duration");
            if (!"1".equals(child(t, "Milestone")) && ds != null) {
                Matcher m = Pattern.compile("PT(\\d+)H(\\d+)M(\\d+)S").matcher(ds);
                if (!m.matches()) throw new PlatformException.Invalid("Task " + uid + ": duration " + ds + " is not of the form PT40H0M0S.");
                dur = (int) Math.round((Integer.parseInt(m.group(1)) * 60.0 + Integer.parseInt(m.group(2))) / minutesPerDay);
            }
            List<String> preds = new ArrayList<>();
            for (Element l : children(t, "PredecessorLink")) {
                String pu = child(l, "PredecessorUID");
                if (!idByUid.containsKey(pu)) { warnings.add("Task " + uid + ": predecessor " + pu + " is a summary task or unknown; link skipped."); continue; }
                int type = child(l, "Type") == null ? 1 : Integer.parseInt(child(l, "Type"));
                if (type < 0 || type > 3) throw new PlatformException.Invalid("Task " + uid + ": link type " + type + " is not 0 to 3.");
                String lf = child(l, "LagFormat");
                boolean percent = lf != null && List.of("19", "20", "51", "52").contains(lf);
                if (percent) warnings.add("Task " + uid + ": a percentage lag is not supported; treated as 0.");
                int lag = percent || child(l, "LinkLag") == null ? 0 : (int) Math.round(Integer.parseInt(child(l, "LinkLag")) / 10.0 / minutesPerDay);
                preds.add(idByUid.get(pu) + " " + fmt(MSP_TYPES[type], lag));
            }
            String nb = null;
            if ("4".equals(child(t, "ConstraintType"))) nb = date(child(t, "ConstraintDate"));
            else if (child(t, "ConstraintType") != null && !"0".equals(child(t, "ConstraintType"))) warnings.add("Task " + uid + ": constraint type " + child(t, "ConstraintType") + " is not carried over (only Start No Earlier Than).");
            Map<String, Object> ln = line(idByUid.get(uid), child(t, "Name") == null ? idByUid.get(uid) : child(t, "Name"), dur, String.join(", ", preds), child(t, "Text1"), nb, date(child(t, "Deadline")));
            if (child(t, "FixedCost") != null && minor(child(t, "FixedCost")) > 0) ln.put("cost", minor(child(t, "FixedCost")));
            lines.add(ln);
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("The file has no tasks.");
        // resources and assignments
        List<ResourceData> resources = new ArrayList<>();
        Map<String, String> resCodeByUid = new LinkedHashMap<>();
        Element res = first(doc, "Resources");
        if (res != null) for (Element r : children(res, "Resource")) {
            String uid = child(r, "UID");
            if (uid == null || "0".equals(uid) || child(r, "Name") == null || (child(r, "Type") != null && !"1".equals(child(r, "Type")))) continue;
            String code = code(child(r, "Name"), child(r, "Initials"));
            resCodeByUid.put(uid, code);
            Long cap = null;
            if (child(r, "MaxUnits") != null) { double mu = Double.parseDouble(child(r, "MaxUnits")); cap = Math.max(1, Math.round(mu)); if (mu != Math.rint(mu)) warnings.add("Resource " + code + ": " + mu + " maximum units is rounded to " + cap + " (whole units only)."); }
            resources.add(new ResourceData(code, child(r, "Name"), cap));
        }
        Element asg = first(doc, "Assignments");
        if (asg != null) for (Element a : children(asg, "Assignment")) {
            String tu = child(a, "TaskUID"), ru = child(a, "ResourceUID");
            if (!idByUid.containsKey(tu) || !resCodeByUid.containsKey(ru)) continue;
            Map<String, Object> ln = lines.stream().filter(l -> Data.str(l, "id").equals(idByUid.get(tu))).findFirst().orElse(null);
            if (ln == null) continue;
            if (ln.get("resource") != null) { warnings.add("Task " + tu + ": more than one resource is assigned; only the first is kept (one resource per activity)."); continue; }
            ln.put("resource", resCodeByUid.get(ru));
            double u = child(a, "Units") == null ? 1 : Double.parseDouble(child(a, "Units"));
            ln.put("units", Math.max(1, Math.round(u)));
            if (u != Math.rint(u)) warnings.add("Task " + tu + ": " + u + " assignment units are rounded to " + Math.max(1, Math.round(u)) + ".");
        }
        // calendar
        CalendarData cal = null;
        Element cals = first(doc, "Calendars");
        String calUid = child(root, "CalendarUID");
        if (cals != null && calUid != null) for (Element c : children(cals, "Calendar")) if (calUid.equals(child(c, "UID"))) {
            List<String> work = new ArrayList<>(), hol = new ArrayList<>();
            Element wd = children(c, "WeekDays").isEmpty() ? null : children(c, "WeekDays").get(0);
            Map<Integer, Boolean> working = new java.util.TreeMap<>();
            if (wd != null) for (Element w : children(wd, "WeekDay")) if (child(w, "DayType") != null && !"0".equals(child(w, "DayType"))) working.put(Integer.parseInt(child(w, "DayType")), "1".equals(child(w, "DayWorking")));
            int[] order = {2, 3, 4, 5, 6, 7, 1};           // MS Project: 1 = Sunday ... 7 = Saturday
            for (int i = 0; i < 7; i++) if (Boolean.TRUE.equals(working.get(order[i]))) work.add(DAY3[i]);
            Element ex = children(c, "Exceptions").isEmpty() ? null : children(c, "Exceptions").get(0);
            if (ex != null) for (Element e : children(ex, "Exception")) {
                if (!"0".equals(child(e, "DayWorking"))) continue;
                Element tp = children(e, "TimePeriod").isEmpty() ? null : children(e, "TimePeriod").get(0);
                if (tp != null && child(tp, "FromDate") != null && child(tp, "ToDate") != null) hol.addAll(expand(child(tp, "FromDate"), child(tp, "ToDate"), warnings));
            }
            cal = new CalendarData(child(c, "Name"), work.isEmpty() ? null : workdays(work), hol);
        }
        return new Imported(child(root, "Name"), lines, warnings, new Extras(cal, resources));
    }

    private static String exportMsp(String name, List<Map<String, Object>> lines, int hpd, Extras x) {
        int mpd = hpd * 60;
        Map<String, Integer> uid = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) uid.put(Data.str(lines.get(i), "id"), i + 1);
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Project xmlns=\"http://schemas.microsoft.com/project\">\n  <Name>" + esc(name) + "</Name>\n  <MinutesPerDay>" + mpd + "</MinutesPerDay>\n" + (x.calendar() == null ? "" : "  <CalendarUID>1</CalendarUID>\n") + mspCalendars(x.calendar()) + "  <Tasks>\n");
        b.append("    <Task><UID>0</UID><ID>0</ID><Name>").append(esc(name)).append("</Name><Summary>1</Summary></Task>\n");
        for (Map<String, Object> l : lines) {
            long d = Data.lng(l, "duration");
            b.append("    <Task><UID>").append(uid.get(Data.str(l, "id"))).append("</UID><ID>").append(uid.get(Data.str(l, "id"))).append("</ID><Name>").append(esc(Data.str(l, "name"))).append("</Name><WBS>").append(esc(Data.str(l, "id"))).append("</WBS>");
            if (Data.str(l, "wbs") != null) b.append("<Text1>").append(esc(Data.str(l, "wbs"))).append("</Text1>");
            b.append("<Summary>0</Summary><Milestone>").append(d == 0 ? 1 : 0).append("</Milestone><Duration>PT").append(d * hpd).append("H0M0S</Duration>");
            if (Data.str(l, "notBefore") != null) b.append("<ConstraintType>4</ConstraintType><ConstraintDate>").append(Data.str(l, "notBefore")).append("T08:00:00</ConstraintDate>");
            if (Data.str(l, "deadline") != null) b.append("<Deadline>").append(Data.str(l, "deadline")).append("T17:00:00</Deadline>");
            if (l.get("cost") != null && Data.lng(l, "cost") > 0) b.append("<FixedCost>").append(major(Data.lng(l, "cost"))).append("</FixedCost>");
            for (NetworkService.PredRef p : NetworkService.parsePreds(Data.str(l, "preds"), null)) {
                int ti = List.of(MSP_TYPES).indexOf(p.type());
                b.append("<PredecessorLink><PredecessorUID>").append(uid.get(p.id())).append("</PredecessorUID><Type>").append(ti).append("</Type><LinkLag>").append((long) p.lag() * mpd * 10).append("</LinkLag><LagFormat>7</LagFormat></PredecessorLink>");
            }
            b.append("</Task>\n");
        }
        b.append("  </Tasks>\n");
        Map<String, Integer> ruid = new LinkedHashMap<>();
        for (ResourceData r : x.resources()) ruid.put(r.code(), ruid.size() + 1);
        for (Map<String, Object> l : lines) if (Data.str(l, "resource") != null && !ruid.containsKey(Data.str(l, "resource"))) ruid.put(Data.str(l, "resource"), ruid.size() + 1);
        if (!ruid.isEmpty()) {
            b.append("  <Resources>\n");
            for (Map.Entry<String, Integer> e : ruid.entrySet()) {
                ResourceData rd = x.resources().stream().filter(r -> r.code().equals(e.getKey())).findFirst().orElse(null);
                b.append("    <Resource><UID>").append(e.getValue()).append("</UID><ID>").append(e.getValue()).append("</ID><Name>").append(esc(rd == null ? e.getKey() : rd.name())).append("</Name><Initials>").append(esc(e.getKey())).append("</Initials><Type>1</Type>");
                if (rd != null && rd.capacityPerDay() != null) b.append("<MaxUnits>").append(rd.capacityPerDay()).append(".0</MaxUnits>");
                b.append("</Resource>\n");
            }
            b.append("  </Resources>\n  <Assignments>\n");
            int a = 1;
            for (Map<String, Object> l : lines) if (Data.str(l, "resource") != null)
                b.append("    <Assignment><UID>").append(a++).append("</UID><TaskUID>").append(uid.get(Data.str(l, "id"))).append("</TaskUID><ResourceUID>").append(ruid.get(Data.str(l, "resource"))).append("</ResourceUID><Units>").append(l.get("units") == null ? 1 : Data.lng(l, "units")).append(".0</Units></Assignment>\n");
            b.append("  </Assignments>\n");
        }
        return b.append("</Project>\n").toString();
    }

    private static String mspCalendars(CalendarData c) {
        if (c == null) return "";
        StringBuilder b = new StringBuilder("  <Calendars>\n    <Calendar><UID>1</UID><Name>").append(esc(c.name())).append("</Name><IsBaseCalendar>1</IsBaseCalendar><WeekDays>");
        List<String> work = c.workdays() == null || c.workdays().isBlank() ? List.of("MON", "TUE", "WED", "THU", "FRI") : List.of(c.workdays().split("[,\\s]+"));
        int[] type = {2, 3, 4, 5, 6, 7, 1};
        for (int i = 0; i < 7; i++) b.append("<WeekDay><DayType>").append(type[i]).append("</DayType><DayWorking>").append(work.contains(DAY3[i]) ? 1 : 0).append("</DayWorking></WeekDay>");
        b.append("</WeekDays>");
        if (!c.holidays().isEmpty()) {
            b.append("<Exceptions>");
            for (String h : c.holidays()) b.append("<Exception><EnteredByOccurrences>0</EnteredByOccurrences><TimePeriod><FromDate>").append(h).append("T00:00:00</FromDate><ToDate>").append(h).append("T23:59:00</ToDate></TimePeriod><DayWorking>0</DayWorking></Exception>");
            b.append("</Exceptions>");
        }
        return b.append("</Calendar>\n  </Calendars>\n").toString();
    }

    // ---- Primavera P6 XER -------------------------------------------------------------------------------------------------------------------

    private static final Map<String, String> XER_TYPES = Map.of("PR_FS", "FS", "PR_SS", "SS", "PR_FF", "FF", "PR_SF", "SF");

    private static Imported parseXer(String content, int hpd) {
        Map<String, List<Map<String, String>>> tables = new LinkedHashMap<>();
        String table = null;
        List<String> fields = List.of();
        for (String raw : content.split("\\R")) {
            if (raw.startsWith("%T\t")) { table = raw.substring(3).trim(); tables.put(table, new ArrayList<>()); }
            else if (raw.startsWith("%F\t")) fields = List.of(raw.substring(3).split("\t", -1));
            else if (raw.startsWith("%R\t") && table != null) {
                String[] v = raw.substring(3).split("\t", -1);
                Map<String, String> row = new LinkedHashMap<>();
                for (int i = 0; i < fields.size() && i < v.length; i++) row.put(fields.get(i), v[i].trim());
                tables.get(table).add(row);
            }
        }
        if (!content.startsWith("ERMHDR")) throw new PlatformException.Invalid("Not a Primavera XER file (it must start with ERMHDR).");
        List<Map<String, String>> tasks = tables.get("TASK");
        if (tasks == null || tasks.isEmpty()) throw new PlatformException.Invalid("The XER file has no TASK table.");
        List<String> warnings = new ArrayList<>();
        Map<String, String> codeById = new LinkedHashMap<>();
        for (Map<String, String> t : tasks) codeById.put(t.get("task_id"), t.get("task_code") == null || t.get("task_code").isBlank() ? "T" + t.get("task_id") : t.get("task_code"));
        Map<String, List<String>> preds = new LinkedHashMap<>();
        for (Map<String, String> r : tables.getOrDefault("TASKPRED", List.of())) {
            String succ = r.get("task_id"), pred = r.get("pred_task_id");
            if (!codeById.containsKey(succ) || !codeById.containsKey(pred)) { warnings.add("A relationship refers to a task in another project; skipped."); continue; }
            String type = XER_TYPES.get(r.get("pred_type"));
            if (type == null) throw new PlatformException.Invalid("Unknown relationship type " + r.get("pred_type") + ".");
            int lag = r.get("lag_hr_cnt") == null || r.get("lag_hr_cnt").isBlank() ? 0 : days(Double.parseDouble(r.get("lag_hr_cnt")), hpd);
            preds.computeIfAbsent(succ, k -> new ArrayList<>()).add(codeById.get(pred) + " " + fmt(type, lag));
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, String> t : tasks) {
            String type = t.getOrDefault("task_type", "");
            int dur = type.contains("Mile") ? 0 : days(t.get("target_drtn_hr_cnt") == null || t.get("target_drtn_hr_cnt").isBlank() ? 0 : Double.parseDouble(t.get("target_drtn_hr_cnt")), hpd);
            String nb = "CS_MSOA".equals(t.get("cstr_type")) ? date(t.get("cstr_date")) : null, dl = "CS_MEOB".equals(t.get("cstr_type2")) ? date(t.get("cstr_date2")) : null;
            if (t.get("cstr_type") != null && !t.get("cstr_type").isBlank() && nb == null) warnings.add("Task " + codeById.get(t.get("task_id")) + ": constraint " + t.get("cstr_type") + " is not carried over (only Start On or After).");
            lines.add(line(codeById.get(t.get("task_id")), t.get("task_name") == null || t.get("task_name").isBlank() ? codeById.get(t.get("task_id")) : t.get("task_name"), dur, String.join(", ", preds.getOrDefault(t.get("task_id"), List.of())), null, nb, dl));
        }
        String name = tables.containsKey("PROJECT") && !tables.get("PROJECT").isEmpty() ? tables.get("PROJECT").get(0).get("proj_short_name") : null;
        List<ResourceData> resources = new ArrayList<>();
        Map<String, String> rcode = new LinkedHashMap<>();
        for (Map<String, String> r : tables.getOrDefault("RSRC", List.of())) {
            String c = code(r.get("rsrc_name"), r.get("rsrc_short_name"));
            rcode.put(r.get("rsrc_id"), c); resources.add(new ResourceData(c, r.get("rsrc_name") == null || r.get("rsrc_name").isBlank() ? c : r.get("rsrc_name"), null));
        }
        Map<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) byCode.put(Data.str(l, "id"), l);
        for (Map<String, String> r : tables.getOrDefault("TASKRSRC", List.of())) {
            String tc = codeById.get(r.get("task_id")), rc = rcode.get(r.get("rsrc_id"));
            Map<String, Object> ln = tc == null ? null : byCode.get(tc);
            if (ln == null || rc == null) continue;
            if (ln.get("resource") != null) { warnings.add("Task " + tc + ": more than one resource is assigned; only the first is kept (one resource per activity)."); continue; }
            ln.put("resource", rc);
            long dur = Data.lng(ln, "duration");
            double qty = r.get("target_qty") == null || r.get("target_qty").isBlank() ? 0 : Double.parseDouble(r.get("target_qty"));
            ln.put("units", dur > 0 && qty > 0 ? Math.max(1, Math.round(qty / (dur * hpd))) : 1L);
            if (r.get("target_cost") != null && !r.get("target_cost").isBlank() && minor(r.get("target_cost")) > 0) ln.put("cost", minor(r.get("target_cost")));
        }
        if (tables.containsKey("CALENDAR")) warnings.add("Calendars in a XER file use P6's own encoding (clndr_data) and are not read; configure the working calendar in AlphaVyne.");
        return new Imported(name, lines, warnings, new Extras(null, resources));
    }

    private static String exportXer(String name, List<Map<String, Object>> lines, int hpd, Extras x) {
        StringBuilder b = new StringBuilder("ERMHDR\t8.4\t2026-01-01\tProject\talphavyne\tAlphaVyne\tdbxDatabaseNoName\tProject Management\tUSD\n");
        b.append("%T\tPROJECT\n%F\tproj_id\tproj_short_name\n%R\t1\t").append(name.replace('\t', ' ')).append("\n");
        b.append("%T\tTASK\n%F\ttask_id\tproj_id\ttask_code\ttask_name\ttask_type\ttarget_drtn_hr_cnt\tcstr_type\tcstr_date\tcstr_type2\tcstr_date2\n");
        Map<String, Integer> tid = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) tid.put(Data.str(lines.get(i), "id"), 100 + i);
        for (Map<String, Object> l : lines) {
            long d = Data.lng(l, "duration");
            b.append("%R\t").append(tid.get(Data.str(l, "id"))).append("\t1\t").append(Data.str(l, "id")).append('\t').append(Data.str(l, "name").replace('\t', ' ')).append('\t').append(d == 0 ? "TT_Mile" : "TT_Task").append('\t').append(d * hpd).append('\t')
                    .append(Data.str(l, "notBefore") == null ? "\t" : "CS_MSOA\t" + Data.str(l, "notBefore") + " 08:00").append('\t').append(Data.str(l, "deadline") == null ? "\t" : "CS_MEOB\t" + Data.str(l, "deadline") + " 17:00").append('\n');
        }
        b.append("%T\tTASKPRED\n%F\ttask_pred_id\ttask_id\tpred_task_id\tproj_id\tpred_proj_id\tpred_type\tlag_hr_cnt\n");
        int n = 1;
        for (Map<String, Object> l : lines) for (NetworkService.PredRef p : NetworkService.parsePreds(Data.str(l, "preds"), null))
            b.append("%R\t").append(n++).append('\t').append(tid.get(Data.str(l, "id"))).append('\t').append(tid.get(p.id())).append("\t1\t1\tPR_").append(p.type()).append('\t').append(p.lag() * hpd).append('\n');
        Map<String, Integer> rid = new LinkedHashMap<>();
        for (ResourceData r : x.resources()) rid.put(r.code(), 500 + rid.size());
        for (Map<String, Object> l : lines) if (Data.str(l, "resource") != null && !rid.containsKey(Data.str(l, "resource"))) rid.put(Data.str(l, "resource"), 500 + rid.size());
        if (!rid.isEmpty()) {
            b.append("%T\tRSRC\n%F\trsrc_id\trsrc_short_name\trsrc_name\trsrc_type\n");
            for (Map.Entry<String, Integer> e : rid.entrySet()) {
                ResourceData rd = x.resources().stream().filter(r -> r.code().equals(e.getKey())).findFirst().orElse(null);
                b.append("%R\t").append(e.getValue()).append('\t').append(e.getKey()).append('\t').append((rd == null ? e.getKey() : rd.name()).replace('\t', ' ')).append("\tRT_Labor\n");
            }
            b.append("%T\tTASKRSRC\n%F\ttaskrsrc_id\ttask_id\tproj_id\trsrc_id\ttarget_qty\ttarget_cost\n");
            int k = 1;
            for (Map<String, Object> l : lines) if (Data.str(l, "resource") != null)
                b.append("%R\t").append(k++).append('\t').append(tid.get(Data.str(l, "id"))).append("\t1\t").append(rid.get(Data.str(l, "resource"))).append('\t').append((l.get("units") == null ? 1 : Data.lng(l, "units")) * Data.lng(l, "duration") * hpd).append('\t').append(l.get("cost") == null ? "0" : major(Data.lng(l, "cost"))).append('\n');
        }
        return b.append("%E\n").toString();
    }

    // ---- Primavera P6 XML (PMXML subset) ---------------------------------------------------------------------------------------------------

    private static final Map<String, String> PMXML_TYPES = Map.of("Finish to Start", "FS", "Start to Start", "SS", "Finish to Finish", "FF", "Start to Finish", "SF");

    private static Imported parsePmxml(String content, int hpd) {
        Document doc = xml(content);
        Element project = first(doc, "Project");
        if (project == null) throw new PlatformException.Invalid("Not a P6 XML file (no Project element).");
        Map<String, String> codeByOid = new LinkedHashMap<>();
        List<Element> acts = new ArrayList<>();
        for (Element a : children(project, "Activity")) { acts.add(a); codeByOid.put(child(a, "ObjectId"), child(a, "Id") == null ? "T" + child(a, "ObjectId") : child(a, "Id")); }
        if (acts.isEmpty()) throw new PlatformException.Invalid("The file has no activities.");
        Map<String, List<String>> preds = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        for (Element r : children(project, "Relationship")) {
            String s = child(r, "SuccessorActivityObjectId"), p = child(r, "PredecessorActivityObjectId");
            String type = PMXML_TYPES.get(child(r, "Type"));
            if (type == null) throw new PlatformException.Invalid("Unknown relationship type " + child(r, "Type") + ".");
            if (!codeByOid.containsKey(s) || !codeByOid.containsKey(p)) { warnings.add("A relationship refers to an activity outside the project; skipped."); continue; }
            int lag = child(r, "Lag") == null ? 0 : days(Double.parseDouble(child(r, "Lag")), hpd);
            preds.computeIfAbsent(s, k -> new ArrayList<>()).add(codeByOid.get(p) + " " + fmt(type, lag));
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Element a : acts) {
            String t = child(a, "Type") == null ? "" : child(a, "Type");
            int dur = t.contains("Milestone") ? 0 : days(child(a, "PlannedDuration") == null ? 0 : Double.parseDouble(child(a, "PlannedDuration")), hpd);
            String nb = "Start On or After".equals(child(a, "PrimaryConstraintType")) ? date(child(a, "PrimaryConstraintDate")) : null, dl = "Finish On or Before".equals(child(a, "SecondaryConstraintType")) ? date(child(a, "SecondaryConstraintDate")) : null;
            lines.add(line(codeByOid.get(child(a, "ObjectId")), child(a, "Name") == null ? codeByOid.get(child(a, "ObjectId")) : child(a, "Name"), dur, String.join(", ", preds.getOrDefault(child(a, "ObjectId"), List.of())), null, nb, dl));
        }
        Map<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) byCode.put(Data.str(l, "id"), l);
        Map<String, String> rcode = new LinkedHashMap<>();
        List<ResourceData> resources = new ArrayList<>();
        NodeList rl = doc.getElementsByTagName("Resource");
        for (int i = 0; i < rl.getLength(); i++) {
            Element r = (Element) rl.item(i);
            if (child(r, "ObjectId") == null) continue;
            String c = code(child(r, "Name"), child(r, "Id"));
            rcode.put(child(r, "ObjectId"), c); resources.add(new ResourceData(c, child(r, "Name") == null ? c : child(r, "Name"), null));
        }
        for (Element ra : children(project, "ResourceAssignment")) {
            String ac = codeByOid.get(child(ra, "ActivityObjectId")), rc = rcode.get(child(ra, "ResourceObjectId"));
            Map<String, Object> ln = ac == null ? null : byCode.get(ac);
            if (ln == null || rc == null) continue;
            if (ln.get("resource") != null) { warnings.add("Activity " + ac + ": more than one resource is assigned; only the first is kept (one resource per activity)."); continue; }
            ln.put("resource", rc);
            long dur = Data.lng(ln, "duration");
            double units = child(ra, "PlannedUnits") == null ? 0 : Double.parseDouble(child(ra, "PlannedUnits"));
            ln.put("units", dur > 0 && units > 0 ? Math.max(1, Math.round(units / (dur * hpd))) : 1L);
            if (child(ra, "PlannedCost") != null && minor(child(ra, "PlannedCost")) > 0) ln.put("cost", minor(child(ra, "PlannedCost")));
        }
        CalendarData cal = null;
        NodeList cl = doc.getElementsByTagName("Calendar");
        String wanted = acts.isEmpty() ? null : child(acts.get(0), "CalendarObjectId");
        for (int i = 0; i < cl.getLength() && cal == null; i++) {
            Element c = (Element) cl.item(i);
            if (wanted != null && !wanted.equals(child(c, "ObjectId"))) continue;
            List<String> work = new ArrayList<>(), hol = new ArrayList<>();
            Element sww = children(c, "StandardWorkWeek").isEmpty() ? null : children(c, "StandardWorkWeek").get(0);
            if (sww != null) {
                java.util.Set<String> days = new java.util.HashSet<>();
                for (Element h : children(sww, "StandardWorkHours")) if (!children(h, "WorkTime").isEmpty() && child(h, "DayOfWeek") != null) days.add(child(h, "DayOfWeek").substring(0, 3).toUpperCase(java.util.Locale.ROOT));
                for (String d : DAY3) if (days.contains(d)) work.add(d);
            }
            Element hs = children(c, "HolidayOrExceptions").isEmpty() ? null : children(c, "HolidayOrExceptions").get(0);
            if (hs != null) for (Element h : children(hs, "HolidayOrException")) if (child(h, "Date") != null) hol.add(date(child(h, "Date")));
            if (!work.isEmpty() || !hol.isEmpty()) cal = new CalendarData(child(c, "Name"), work.isEmpty() ? null : workdays(work), hol);
        }
        return new Imported(child(project, "Name"), lines, warnings, new Extras(cal, resources));
    }

    private static String exportPmxml(String name, List<Map<String, Object>> lines, int hpd, Extras x) {
        Map<String, Integer> oid = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) oid.put(Data.str(lines.get(i), "id"), 100 + i);
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<APIBusinessObjects xmlns=\"http://xmlns.oracle.com/Primavera/P6/V8.4/API/BusinessObjects\">\n" + pmxmlCalendarAndResources(x, lines) + "  <Project>\n    <ObjectId>1</ObjectId>\n    <Name>" + esc(name) + "</Name>\n");
        for (Map<String, Object> l : lines) {
            long d = Data.lng(l, "duration");
            b.append("    <Activity><ObjectId>").append(oid.get(Data.str(l, "id"))).append("</ObjectId><Id>").append(esc(Data.str(l, "id"))).append("</Id><Name>").append(esc(Data.str(l, "name"))).append("</Name><Type>").append(d == 0 ? "Finish Milestone" : "Task Dependent").append("</Type><PlannedDuration>").append(d * hpd).append("</PlannedDuration>");
            if (Data.str(l, "notBefore") != null) b.append("<PrimaryConstraintType>Start On or After</PrimaryConstraintType><PrimaryConstraintDate>").append(Data.str(l, "notBefore")).append("T08:00:00</PrimaryConstraintDate>");
            if (Data.str(l, "deadline") != null) b.append("<SecondaryConstraintType>Finish On or Before</SecondaryConstraintType><SecondaryConstraintDate>").append(Data.str(l, "deadline")).append("T17:00:00</SecondaryConstraintDate>");
            b.append("</Activity>\n");
        }
        for (Map<String, Object> l : lines) for (NetworkService.PredRef p : NetworkService.parsePreds(Data.str(l, "preds"), null)) {
            String type = PMXML_TYPES.entrySet().stream().filter(e -> e.getValue().equals(p.type())).findFirst().orElseThrow().getKey();
            b.append("    <Relationship><PredecessorActivityObjectId>").append(oid.get(p.id())).append("</PredecessorActivityObjectId><SuccessorActivityObjectId>").append(oid.get(Data.str(l, "id"))).append("</SuccessorActivityObjectId><Type>").append(type).append("</Type><Lag>").append(p.lag() * hpd).append("</Lag></Relationship>\n");
        }
        int ra = 1;
        for (Map<String, Object> l : lines) if (Data.str(l, "resource") != null)
            b.append("    <ResourceAssignment><ObjectId>").append(ra++).append("</ObjectId><ActivityObjectId>").append(oid.get(Data.str(l, "id"))).append("</ActivityObjectId><ResourceObjectId>").append(resourceOid(x, lines, Data.str(l, "resource")))
                    .append("</ResourceObjectId><PlannedUnits>").append((l.get("units") == null ? 1 : Data.lng(l, "units")) * Data.lng(l, "duration") * hpd).append("</PlannedUnits><PlannedCost>").append(l.get("cost") == null ? "0" : major(Data.lng(l, "cost"))).append("</PlannedCost></ResourceAssignment>\n");
        return b.append("  </Project>\n</APIBusinessObjects>\n").toString();
    }

    private static int resourceOid(Extras x, List<Map<String, Object>> lines, String code) {
        List<String> all = new ArrayList<>();
        for (ResourceData r : x.resources()) all.add(r.code());
        for (Map<String, Object> l : lines) if (Data.str(l, "resource") != null && !all.contains(Data.str(l, "resource"))) all.add(Data.str(l, "resource"));
        return 700 + all.indexOf(code);
    }

    private static String pmxmlCalendarAndResources(Extras x, List<Map<String, Object>> lines) {
        StringBuilder b = new StringBuilder();
        CalendarData c = x.calendar();
        if (c != null) {
            b.append("  <Calendar><ObjectId>1</ObjectId><Name>").append(esc(c.name())).append("</Name><Type>Global</Type><StandardWorkWeek>");
            String[] full = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
            List<String> work = c.workdays() == null || c.workdays().isBlank() ? List.of("MON", "TUE", "WED", "THU", "FRI") : List.of(c.workdays().split("[,\\s]+"));
            for (int i = 0; i < 7; i++) {
                b.append("<StandardWorkHours><DayOfWeek>").append(full[i]).append("</DayOfWeek>");
                if (work.contains(DAY3[i])) b.append("<WorkTime><Start>08:00:00</Start><Finish>16:00:00</Finish></WorkTime>");
                b.append("</StandardWorkHours>");
            }
            b.append("</StandardWorkWeek>");
            if (!c.holidays().isEmpty()) { b.append("<HolidayOrExceptions>"); for (String h : c.holidays()) b.append("<HolidayOrException><Date>").append(h).append("T00:00:00</Date></HolidayOrException>"); b.append("</HolidayOrExceptions>"); }
            b.append("</Calendar>\n");
        }
        List<String> all = new ArrayList<>();
        for (ResourceData r : x.resources()) all.add(r.code());
        for (Map<String, Object> l : lines) if (Data.str(l, "resource") != null && !all.contains(Data.str(l, "resource"))) all.add(Data.str(l, "resource"));
        for (String code : all) {
            ResourceData rd = x.resources().stream().filter(r -> r.code().equals(code)).findFirst().orElse(null);
            b.append("  <Resource><ObjectId>").append(700 + all.indexOf(code)).append("</ObjectId><Id>").append(esc(code)).append("</Id><Name>").append(esc(rd == null ? code : rd.name())).append("</Name><ResourceType>Labor</ResourceType></Resource>\n");
        }
        return b.toString();
    }
}
