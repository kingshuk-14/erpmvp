package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads a bank statement file into the lines of the bank-neutral import (FI-093): SWIFT MT940 and ISO 20022 CAMT.053. Pure parsing, no I/O, no database. Amounts are signed minor units (money in positive).
 * Anything the parser does not understand is an error naming the place, never skipped silently. CAMT.053 is read with external entities and DOCTYPE switched off.
 */
public final class BankStatementParser {
    private BankStatementParser() {}

    public record Line(LocalDate date, String reference, String description, long amount) {}

    /** @param opening null when the file does not carry an opening balance; @param currency null when absent. */
    public record Statement(String format, String account, String currency, Long opening, Long closing, List<Line> lines) {
        /** The bank-neutral CSV: date,reference,description,amount (amount in major units with two decimals). */
        public String csv() {
            StringBuilder sb = new StringBuilder();
            for (Line l : lines) sb.append(l.date()).append(',').append(clean(l.reference())).append(',').append(clean(l.description())).append(',').append(BigDecimal.valueOf(l.amount()).movePointLeft(2).toPlainString()).append('\n');
            return sb.toString();
        }
    }

    static String clean(String s) { return s == null ? "" : s.replace(',', ' ').replaceAll("\\s+", " ").trim(); }

    public static boolean looksStructured(String text) {
        if (text == null) return false;
        String h = text.stripLeading();
        return h.startsWith(":20:") || h.startsWith("{1:") || h.startsWith("<?xml") || h.startsWith("<Document") || h.contains(":61:");
    }

    public static Statement parse(String text) {
        String h = text.stripLeading();
        if (h.startsWith("<")) return camt(text);
        if (h.startsWith(":") || h.startsWith("{1:") || h.contains(":61:")) return mt940(text);
        throw new PlatformException.Invalid("The file is neither an MT940 nor a CAMT.053 statement (BAI2 is not supported).");
    }

    // ---- MT940 ---------------------------------------------------------------------------------------------------------------------------

    static long amount(String s, boolean comma) {
        try { return new BigDecimal(comma ? s.replace(',', '.') : s).movePointRight(2).longValueExact(); }
        catch (RuntimeException e) { throw new PlatformException.Invalid("The amount '" + s + "' is not a number with at most two decimals."); }
    }

    private static LocalDate yymmdd(String s) {
        try { return LocalDate.of(2000 + Integer.parseInt(s.substring(0, 2)), Integer.parseInt(s.substring(2, 4)), Integer.parseInt(s.substring(4, 6))); }
        catch (RuntimeException e) { throw new PlatformException.Invalid("The date '" + s + "' is not YYMMDD."); }
    }

    /** Balance field body: C/D, YYMMDD, currency (3), amount with comma. Returns {signed minor units, currency}. */
    private static Object[] balance(String body) {
        if (body.length() < 11) throw new PlatformException.Invalid("A balance field is too short: " + body);
        long a = amount(body.substring(10).trim(), true);
        char dc = body.charAt(0);
        if (dc != 'C' && dc != 'D') throw new PlatformException.Invalid("A balance must start with C or D: " + body);
        return new Object[] {dc == 'D' ? -a : a, body.substring(7, 10)};
    }

    static Statement mt940(String text) {
        String t = text.replace("\r", "");
        int start = t.indexOf(":20:");
        if (start < 0) throw new PlatformException.Invalid("No :20: field: this is not an MT940 statement.");
        t = t.substring(start);
        // split into fields: a field starts at a line beginning with :tag:
        List<String[]> fields = new ArrayList<>();
        String tag = null; StringBuilder body = new StringBuilder();
        for (String raw : t.split("\n")) {
            String line = raw;
            if (line.startsWith("-}") || line.equals("-") || line.startsWith("}")) continue;
            if (line.matches("^:[0-9]{2}[A-Z]?:.*")) {
                if (tag != null) fields.add(new String[] {tag, body.toString()});
                int c = line.indexOf(':', 1);
                tag = line.substring(1, c); body = new StringBuilder(line.substring(c + 1));
            } else if (tag != null) body.append('\n').append(line);
        }
        if (tag != null) fields.add(new String[] {tag, body.toString()});
        String account = null, currency = null;
        Long opening = null, closing = null;
        List<Line> lines = new ArrayList<>();
        LocalDate d = null; String ref = null, bankRef = null; long amt = 0; boolean open = false;
        StringBuilder info = new StringBuilder();
        int n = 0;
        for (String[] f : fields) {
            switch (f[0]) {
                case "25" -> account = f[1].trim();
                case "60F", "60M" -> { Object[] b = balance(f[1].trim()); if (opening == null) { opening = (Long) b[0]; currency = (String) b[1]; } }
                case "62F", "62M" -> { Object[] b = balance(f[1].trim()); closing = (Long) b[0]; if (currency == null) currency = (String) b[1]; }
                case "61" -> {
                    if (open) lines.add(new Line(d, ref, info.toString().trim(), amt));
                    n++;
                    String s = f[1].replace("\n", " ").trim();
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d{6})(\\d{4})?(R?[CD])([A-Z])?([0-9]+,[0-9]{0,2})([A-Z][A-Z0-9]{3})([^/]*?)(?://(.*))?$").matcher(s);
                    if (!m.matches()) throw new PlatformException.Invalid("Statement line " + n + " (:61:) is not understood: " + s);
                    d = yymmdd(m.group(1));
                    long a = amount(m.group(5), true);
                    if (a == 0) throw new PlatformException.Invalid("Statement line " + n + " has the amount zero.");
                    amt = m.group(3).endsWith("D") ? -a : a;
                    if (m.group(3).startsWith("R")) amt = -amt;   // reversal of a credit or debit
                    String cust = m.group(7) == null ? "" : m.group(7).trim(); bankRef = m.group(8) == null ? "" : m.group(8).trim();
                    ref = cust.isEmpty() || cust.equals("NONREF") ? (bankRef.isEmpty() ? "NONREF" : bankRef) : cust;
                    info = new StringBuilder(); open = true;
                }
                case "86" -> { if (open) info.append(f[1].replace("\n", " ").replaceAll("\\?\\d{2}", " ").trim()); }
                default -> { /* :20:, :28C:, :64:, :65: and others carry nothing the lines need */ }
            }
        }
        if (open) lines.add(new Line(d, ref, info.toString().trim(), amt));
        if (lines.isEmpty()) throw new PlatformException.Invalid("The MT940 file has no statement lines (:61:).");
        return new Statement("MT940", account, currency, opening, closing, lines);
    }

    // ---- CAMT.053 ------------------------------------------------------------------------------------------------------------------------

    private static String text(Element parent, String... path) {
        Node cur = parent;
        for (String p : path) {
            Node next = null;
            NodeList kids = cur.getChildNodes();
            for (int i = 0; i < kids.getLength(); i++) if (kids.item(i) instanceof Element e && local(e).equals(p)) { next = e; break; }
            if (next == null) return null;
            cur = next;
        }
        return cur.getTextContent() == null ? null : cur.getTextContent().trim();
    }

    private static String local(Element e) { String n = e.getTagName(); int i = n.indexOf(':'); return i < 0 ? n : n.substring(i + 1); }

    private static List<Element> all(Element root, String name) {
        List<Element> out = new ArrayList<>();
        NodeList nl = root.getElementsByTagName("*");
        for (int i = 0; i < nl.getLength(); i++) if (nl.item(i) instanceof Element e && local(e).equals(name)) out.add(e);
        return out;
    }

    static Statement camt(String xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setXIncludeAware(false); f.setExpandEntityReferences(false);
            Element root = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
            List<Element> stmts = all(root, "Stmt");
            if (stmts.size() != 1) throw new PlatformException.Invalid("A CAMT.053 file with " + stmts.size() + " statements: import one statement at a time.");
            Element st = stmts.get(0);
            String account = text(st, "Acct", "Id", "IBAN");
            if (account == null) account = text(st, "Acct", "Id", "Othr", "Id");
            String currency = text(st, "Acct", "Ccy");
            Long opening = null, closing = null;
            for (Element b : all(st, "Bal")) {
                String code = text(b, "Tp", "CdOrPrtry", "Cd"), amt = text(b, "Amt"), dc = text(b, "CdtDbtInd");
                if (code == null || amt == null || dc == null) continue;
                long v = amount(amt, false) * ("DBIT".equals(dc) ? -1 : 1);
                if (code.equals("OPBD") || code.equals("PRCD")) { if (opening == null) opening = v; } else if (code.equals("CLBD")) closing = v;
                if (currency == null) for (Node k = b.getFirstChild(); k != null; k = k.getNextSibling()) if (k instanceof Element e && local(e).equals("Amt")) currency = e.getAttribute("Ccy");
            }
            List<Line> lines = new ArrayList<>();
            int n = 0;
            for (Element e : all(st, "Ntry")) {
                n++;
                String amt = text(e, "Amt"), dc = text(e, "CdtDbtInd"), date = text(e, "BookgDt", "Dt");
                if (date == null) date = text(e, "ValDt", "Dt");
                if (date == null) { String dt = text(e, "BookgDt", "DtTm"); if (dt != null && dt.length() >= 10) date = dt.substring(0, 10); }
                if (amt == null || dc == null || date == null) throw new PlatformException.Invalid("Entry " + n + " of the CAMT.053 file has no amount, no credit/debit indicator or no date.");
                long a = amount(amt, false);
                if (a == 0) throw new PlatformException.Invalid("Entry " + n + " has the amount zero.");
                if ("RVSL".equals(text(e, "RvslInd")) || "true".equalsIgnoreCase(text(e, "RvslInd"))) a = -a;
                String ref = text(e, "NtryDtls", "TxDtls", "Refs", "EndToEndId");
                if (ref == null || ref.equals("NOTPROVIDED")) ref = text(e, "AcctSvcrRef");
                if (ref == null) ref = text(e, "NtryRef");
                String info = text(e, "NtryDtls", "TxDtls", "RmtInf", "Ustrd");
                if (info == null) info = text(e, "AddtlNtryInf");
                lines.add(new Line(LocalDate.parse(date), ref == null ? "NONREF" : ref, info == null ? "" : info, "DBIT".equals(dc) ? -a : a));
            }
            if (lines.isEmpty()) throw new PlatformException.Invalid("The CAMT.053 file has no entries.");
            return new Statement("CAMT.053", account, currency, opening, closing, lines);
        } catch (PlatformException e) { throw e;
        } catch (Exception e) { throw new PlatformException.Invalid("The CAMT.053 file could not be read: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " " + e.getMessage().split("\n")[0])); }
    }

    static String upper(String s) { return s == null ? "" : s.toUpperCase(Locale.ROOT); }
}
