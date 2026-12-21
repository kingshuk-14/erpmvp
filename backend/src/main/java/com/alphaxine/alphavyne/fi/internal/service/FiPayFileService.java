package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiA2Pay;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Bank;
import com.alphaxine.alphavyne.fi.internal.domain.Hashing;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Bank payment file of a posted payment run (FI-063). The creditor details come from the vendor's default bank record (a vendor without one, or a payment outside the format's limits, refuses the whole file, so
 * nothing is silently left out). The generated file is stored once per (run, format) with its hash; bank status reports are recorded against its payments. No connection to a bank.
 */
@Component
public class FiPayFileService {
    private static final Pattern PH = Pattern.compile("\\{([A-Za-z]+)}");
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public FiPayFileService(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    private RecordStore st() { return stores.of("fi"); }

    static String xml(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;"); }

    static String amount(long minor, int decimals) {
        String sign = minor < 0 ? "-" : "";
        long a = Math.abs(minor);
        if (decimals == 0) return sign + a;
        long p = 1; for (int i = 0; i < decimals; i++) p *= 10;
        return sign + (a / p) + "." + String.format("%0" + decimals + "d", a % p);
    }

    private Doc bankOf(String vendor) {
        Doc best = null;
        for (Doc b : W3.refs(stores, FiA2Pay.VENDOR_BANK)) {
            if (!vendor.equals(Data.str(b.data(), "vendor"))) continue;
            if (Boolean.TRUE.equals(b.data().get("isDefault"))) return b;
            if (best == null) best = b;
        }
        return best;
    }

    public String companyOfRun(String payrun) { return st().find(FiDocTypes.PAYRUN, payrun).orElseThrow(() -> new PlatformException.Invalid("Payment run " + payrun + " does not exist.")).companyCode(); }

    public String companyOfFile(String file) { return st().find(FiW3Bank.FILE, file).orElseThrow(() -> new PlatformException.Invalid("Payment file " + file + " does not exist.")).companyCode(); }

    @org.springframework.transaction.annotation.Transactional
    public Doc generate(String payrun, String formatCode, Principal by) {
        Doc run = st().find(FiDocTypes.PAYRUN, payrun).orElseThrow(() -> new PlatformException.Invalid("Payment run " + payrun + " does not exist."));
        String company = run.companyCode();
        if (!config.bool(FiW3Bank.CFG_PAYFILE, company)) throw new PlatformException.Conflict("Bank payment files are switched off (" + FiW3Bank.CFG_PAYFILE + ").");
        if (!"POSTED".equals(run.status())) throw new PlatformException.Conflict("Payment run " + payrun + " is " + run.status() + "; only a posted run has a payment file.");
        Doc f = W3.ref(stores, FiW3Bank.FORMAT, formatCode);
        if (f == null || !"ACTIVE".equals(f.status())) throw new PlatformException.Invalid("Payment file format " + formatCode + " does not exist or is switched off.");
        if (!company.equals(Data.str(f.data(), "companyCode"))) throw new PlatformException.Invalid("Format " + formatCode + " belongs to company code " + Data.str(f.data(), "companyCode") + ".");
        String number = "PF-" + payrun + "-" + formatCode;
        var existing = st().find(FiW3Bank.FILE, number);
        if (existing.isPresent()) return existing.get();
        int dec = f.data().get("amountDecimals") == null ? 2 : (int) Data.lng(f.data(), "amountDecimals");
        long min = Data.lng(f.data(), "minAmount"), max = Data.lng(f.data(), "maxAmount");
        List<Map<String, Object>> pays = new ArrayList<>(W3.list(run.data(), "payments"));
        List<String> problems = new ArrayList<>();
        List<Map<String, Object>> items = new ArrayList<>();
        long total = 0; int n = 0;
        for (Map<String, Object> p : pays) {
            long amt = Data.lng(p, "bank");
            if (amt <= 0) continue;
            String vendor = Data.str(p, "vendor");
            Doc b = bankOf(vendor);
            if (b == null) { problems.add("vendor " + vendor + " has no bank record"); continue; }
            if (min > 0 && amt < min) problems.add("vendor " + vendor + ": " + amt + " is below the " + Data.str(f.data(), "paymentMode") + " minimum " + min);
            if (max > 0 && amt > max) problems.add("vendor " + vendor + ": " + amt + " is above the " + Data.str(f.data(), "paymentMode") + " maximum " + max);
            String cur = Data.str(p, "currency");
            n++;
            items.add(Data.mapOf("seq", (long) n, "endToEnd", payrun + "-" + n, "name", Data.str(b.data(), "accountName"), "account", Data.str(b.data(), "accountNumber"), "ifsc", Data.str(b.data(), "ifsc"),
                    "bic", Data.str(b.data(), "swift"), "amount", amt, "currency", cur, "vendor", vendor, "bank", b.number(), "status", "SENT"));
            total += amt;
        }
        if (!problems.isEmpty()) throw new PlatformException.Conflict("The payment file of " + payrun + " cannot be made: " + String.join("; ", problems) + ".");
        if (items.isEmpty()) throw new PlatformException.Invalid("Payment run " + payrun + " has no payment to send to the bank.");
        String date = Data.str(run.data(), "postingDate");
        String type = Data.str(f.data(), "fileType");
        String content = switch (type == null ? "" : type) {
            case "PAIN001" -> pain001(f, run, items, total, dec, date);
            case "DELIMITED" -> delimited(f, items, total, dec, date, payrun);
            default -> throw new PlatformException.Invalid("Format " + formatCode + " has no file type PAIN001 or DELIMITED.");
        };
        Instant now = clock.instant();
        Map<String, Object> d = Data.mapOf("payrun", payrun, "format", formatCode, "fileType", type, "paymentMode", Data.str(f.data(), "paymentMode"), "count", (long) items.size(), "total", total, "content", content,
                "sha256", Hashing.sha256(content), "payments", items);
        return st().insert(new Doc(0, FiW3Bank.FILE, number, company, "GENERATED", null, java.time.LocalDate.parse(date), null, total, d, by.username(), now, by.username(), now, 0));
    }

    private String pain001(Doc f, Doc run, List<Map<String, Object>> items, long total, int dec, String date) {
        String ver = Data.str(f.data(), "schemaVersion") == null ? "pain.001.001.03" : Data.str(f.data(), "schemaVersion");
        String ns = "urn:iso:std:iso:20022:tech:xsd:" + ver;
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Document xmlns=\"" + ns + "\"><CstmrCdtTrfInitn>");
        x.append("<GrpHdr><MsgId>").append(xml(run.number())).append("</MsgId><CreDtTm>").append(date).append("T00:00:00</CreDtTm><NbOfTxs>").append(items.size()).append("</NbOfTxs><CtrlSum>").append(amount(total, dec))
                .append("</CtrlSum><InitgPty><Nm>").append(xml(Data.str(f.data(), "debtorName"))).append("</Nm></InitgPty></GrpHdr>");
        x.append("<PmtInf><PmtInfId>").append(xml(run.number())).append("-1</PmtInfId><PmtMtd>TRF</PmtMtd><NbOfTxs>").append(items.size()).append("</NbOfTxs><CtrlSum>").append(amount(total, dec)).append("</CtrlSum>")
                .append("<PmtTpInf><LclInstrm><Prtry>").append(xml(Data.str(f.data(), "paymentMode"))).append("</Prtry></LclInstrm></PmtTpInf><ReqdExctnDt>").append(date).append("</ReqdExctnDt>")
                .append("<Dbtr><Nm>").append(xml(Data.str(f.data(), "debtorName"))).append("</Nm></Dbtr><DbtrAcct><Id><Othr><Id>").append(xml(Data.str(f.data(), "debtorAccount"))).append("</Id></Othr></Id></DbtrAcct>")
                .append("<DbtrAgt><FinInstnId><BIC>").append(xml(Data.str(f.data(), "debtorBic"))).append("</BIC></FinInstnId></DbtrAgt>");
        for (Map<String, Object> i : items) {
            String agent = Data.str(i, "bic") != null ? "<BIC>" + xml(Data.str(i, "bic")) + "</BIC>" : "<ClrSysMmbId><MmbId>" + xml(Data.str(i, "ifsc")) + "</MmbId></ClrSysMmbId>";
            x.append("<CdtTrfTxInf><PmtId><EndToEndId>").append(xml(Data.str(i, "endToEnd"))).append("</EndToEndId></PmtId><Amt><InstdAmt Ccy=\"").append(xml(Data.str(i, "currency"))).append("\">").append(amount(Data.lng(i, "amount"), dec))
                    .append("</InstdAmt></Amt><CdtrAgt><FinInstnId>").append(agent).append("</FinInstnId></CdtrAgt><Cdtr><Nm>").append(xml(Data.str(i, "name"))).append("</Nm></Cdtr><CdtrAcct><Id><Othr><Id>").append(xml(Data.str(i, "account")))
                    .append("</Id></Othr></Id></CdtrAcct><RmtInf><Ustrd>").append(xml(run.number())).append("</Ustrd></RmtInf></CdtTrfTxInf>");
        }
        return x.append("</PmtInf></CstmrCdtTrfInitn></Document>").toString();
    }

    private String fill(String t, Map<String, String> v) {
        Matcher m = PH.matcher(t);
        StringBuilder sb = new StringBuilder();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(v.getOrDefault(m.group(1), "")));
        m.appendTail(sb);
        return sb.toString();
    }

    private String delimited(Doc f, List<Map<String, Object>> items, long total, int dec, String date, String payrun) {
        String line = Data.str(f.data(), "lineTemplate");
        if (line == null || line.isBlank()) throw new PlatformException.Invalid("The DELIMITED format has no line template.");
        StringBuilder out = new StringBuilder();
        Map<String, String> g = new java.util.HashMap<>(Map.of("count", String.valueOf(items.size()), "total", amount(total, dec), "date", date, "reference", payrun));
        if (Data.str(f.data(), "headerTemplate") != null) out.append(fill(Data.str(f.data(), "headerTemplate"), g)).append('\n');
        for (Map<String, Object> i : items) {
            Map<String, String> v = new java.util.HashMap<>(g);
            for (String k : List.of("seq", "endToEnd", "name", "account", "ifsc", "bic", "currency", "vendor", "bank")) v.put(k, Data.str(i, k) == null ? (k.equals("seq") ? String.valueOf(Data.lng(i, "seq")) : "") : Data.str(i, k));
            v.put("seq", String.valueOf(Data.lng(i, "seq"))); v.put("amount", amount(Data.lng(i, "amount"), dec));
            out.append(fill(line, v)).append('\n');
        }
        if (Data.str(f.data(), "footerTemplate") != null) out.append(fill(Data.str(f.data(), "footerTemplate"), g)).append('\n');
        return out.toString();
    }

    /** Status report of the bank: CSV rows {@code endToEndId,status[,reason]}, status ACCEPTED or REJECTED. Unknown ids refuse the whole upload. */
    @org.springframework.transaction.annotation.Transactional
    public Doc importStatus(String fileNumber, String csv, Principal by) {
        Doc file = st().findForUpdate(FiW3Bank.FILE, fileNumber).orElseThrow(() -> new PlatformException.Invalid("Payment file " + fileNumber + " does not exist."));
        if (!config.bool(FiW3Bank.CFG_PAYFILE, file.companyCode())) throw new PlatformException.Conflict("Bank payment files are switched off (" + FiW3Bank.CFG_PAYFILE + ").");
        List<Map<String, Object>> pays = W3.list(file.data(), "payments");
        int ok = 0;
        for (String row : csv.split("\\r?\\n")) {
            if (row.isBlank()) continue;
            String[] c = row.split(",", 3);
            if (c.length < 2) throw new PlatformException.Invalid("Row \"" + row + "\" needs the end-to-end id and the status.");
            String id = c[0].trim(), status = c[1].trim().toUpperCase();
            if (id.equalsIgnoreCase("endToEndId")) continue;
            if (!status.equals("ACCEPTED") && !status.equals("REJECTED")) throw new PlatformException.Invalid("Status " + c[1] + " is ACCEPTED or REJECTED.");
            Map<String, Object> hit = pays.stream().filter(p -> id.equals(Data.str(p, "endToEnd"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("The file has no payment " + id + "."));
            hit.put("status", status); if (c.length > 2) hit.put("reason", c[2].trim());
            ok++;
        }
        Map<String, Object> d = W3.copy(file.data());
        d.put("payments", pays);
        boolean all = pays.stream().allMatch(p -> !"SENT".equals(Data.str(p, "status")));
        boolean anyRej = pays.stream().anyMatch(p -> "REJECTED".equals(Data.str(p, "status")));
        String st = all ? (anyRej ? "PARTLY_REJECTED" : "ACCEPTED") : "GENERATED";
        Doc u = W3.replace(file, st, d, by.username(), clock.instant());
        W3.update(st(), u);
        return u;
    }

    public List<Doc> list(String company) { return st().list(RecordStore.Query.of(FiW3Bank.FILE).company(company).limit(500)); }
}
