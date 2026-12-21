package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiA2Pay;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Bank;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-063 bank payment files from configured formats (file generation only). */
class FiW3BankTest {
    static void insert(FiW3Env e, String kind, String number, String status, Map<String, Object> data, long amount) {
        e.p.records().of("fi").insert(new Doc(0, kind, number, "1000", status, null, LocalDate.parse("2026-12-20"), "INR", amount, data, "t", Instant.now(), "t", Instant.now(), 0));
    }

    static FiW3Env env(boolean bankForV2) {
        FiW3Env e = FiW3AssetsTest.env();
        insert(e, FiDocTypes.PAYRUN, "PY-1", "POSTED", m("postingDate", "2026-12-20", "payments", List.of(
                m("vendor", "V1", "currency", "INR", "amount", 100_000L, "bank", 98_000L), m("vendor", "V2", "currency", "INR", "amount", 5_050L, "bank", 5_050L))), 105_050L);
        insert(e, "ref." + FiA2Pay.VENDOR_BANK, "B1", "ACTIVE", m("vendor", "V1", "accountName", "Acme & Sons", "accountNumber", "1234567890", "ifsc", "TEST0000001", "isDefault", true), 0);
        if (bankForV2) insert(e, "ref." + FiA2Pay.VENDOR_BANK, "B2", "ACTIVE", m("vendor", "V2", "accountName", "Beta Ltd", "accountNumber", "99887766", "ifsc", "TEST0000002", "isDefault", true), 0);
        return e;
    }

    static void format(FiW3Env e, String code, Map<String, Object> more) {
        Map<String, Object> f = m("name", code, "paymentMode", "NEFT", "companyCode", "1000", "debtorName", "Test Co", "debtorAccount", "5550001", "debtorBic", "TEST0000000");
        f.putAll(more);
        e.ref(FiW3Bank.FORMAT, code, f);
    }

    @Test void theFileIsRefusedWhileOffAndTheFormatIsChecked() {
        FiW3Env e = env(true);
        assertThrows(PlatformException.class, () -> format(e, "BAD", m("fileType", "DELIMITED", "lineTemplate", "{nosuch}")));
        assertThrows(PlatformException.class, () -> format(e, "BAD2", m("fileType", "DELIMITED")));
        format(e, "F1", m("fileType", "PAIN001"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.payfile.generate("PY-1", "F1", e.user)).getMessage().contains("switched off"));
    }

    @Test void aPain001MessageIsBuiltOnceWithEscapedNamesAndControlSums() {
        FiW3Env e = env(true); e.on(FiW3Bank.CFG_PAYFILE);
        format(e, "F1", m("fileType", "PAIN001"));
        Doc f = e.payfile.generate("PY-1", "F1", e.user);
        String x = Data.str(f.data(), "content");
        assertTrue(x.contains("<NbOfTxs>2</NbOfTxs>") && x.contains("<CtrlSum>1030.50</CtrlSum>"), x);
        assertTrue(x.contains("Acme &amp; Sons") && x.contains("<InstdAmt Ccy=\"INR\">980.00</InstdAmt>") && x.contains("<EndToEndId>PY-1-2</EndToEndId>"));
        assertEquals(f.number(), e.payfile.generate("PY-1", "F1", e.user).number(), "one file per run and format");
        assertEquals(64, Data.str(f.data(), "sha256").length());
    }

    @Test void aDelimitedFileUsesTheTemplatesAndTheModeLimitsAndMissingBankDetailsRefuseTheWholeFile() {
        FiW3Env e = env(false); e.on(FiW3Bank.CFG_PAYFILE);
        format(e, "RT", m("fileType", "DELIMITED", "paymentMode", "RTGS", "minAmount", 20_000_000L, "headerTemplate", "H|{count}|{total}", "lineTemplate", "{seq}|{name}|{account}|{ifsc}|{amount}"));
        String why = assertThrows(PlatformException.Conflict.class, () -> e.payfile.generate("PY-1", "RT", e.user)).getMessage();
        assertTrue(why.contains("V2 has no bank record") && why.contains("below the RTGS minimum"), why);
        format(e, "NF", m("fileType", "DELIMITED", "headerTemplate", "H|{count}|{total}", "lineTemplate", "{seq}|{name}|{account}|{ifsc}|{amount}"));
        assertThrows(PlatformException.Conflict.class, () -> e.payfile.generate("PY-1", "NF", e.user));
        insert(e, "ref." + FiA2Pay.VENDOR_BANK, "B2", "ACTIVE", m("vendor", "V2", "accountName", "Beta Ltd", "accountNumber", "99887766", "ifsc", "TEST0000002"), 0);
        Doc f = e.payfile.generate("PY-1", "NF", e.user);
        assertEquals("H|2|1030.50\n1|Acme & Sons|1234567890|TEST0000001|980.00\n2|Beta Ltd|99887766|TEST0000002|50.50", Data.str(f.data(), "content").stripTrailing()); //(f.data(), "content"));
    }

    @Test void theBankStatusReportIsRecordedPerPayment() {
        FiW3Env e = env(true); e.on(FiW3Bank.CFG_PAYFILE);
        format(e, "F1", m("fileType", "PAIN001"));
        Doc f = e.payfile.generate("PY-1", "F1", e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.payfile.importStatus(f.number(), "NOPE,ACCEPTED", e.user));
        assertEquals("GENERATED", e.payfile.importStatus(f.number(), "endToEndId,status,reason\nPY-1-1,ACCEPTED", e.user).status());
        Doc d = e.payfile.importStatus(f.number(), "PY-1-2,REJECTED,Account closed", e.user);
        assertEquals("PARTLY_REJECTED", d.status());
    }

    @Test void aCreditWithOneVirtualAccountBecomesADraftReceiptOnceAndAmbiguousOrUnknownLinesAreLeftForAPerson() {
        FiW3Env e = env(true);
        String c = e.fiEnv.partner("CUSTOMER");
        insert(e, FiDocTypes.BANKSTMT, "BS-1", "IMPORTED", m("bankAccount", "160200", "stmtLines", List.of(
                m("n", 1L, "date", "2026-12-20", "reference", "NEFT VA7700123", "description", "payment", "amount", 50_000L),
                m("n", 2L, "date", "2026-12-20", "reference", "NEFT OTHER", "description", "payment", "amount", 9_000L),
                m("n", 3L, "date", "2026-12-20", "reference", "VA7700123 VA7700456", "description", "two", "amount", 1_000L),
                m("n", 4L, "date", "2026-12-20", "reference", "VA7700123", "description", "debit", "amount", -500L))), 0);
        insert(e, "ref." + FiW3Bank.VIRTUAL_ACCOUNT, "VA7700123", "ACTIVE", m("customer", c, "companyCode", "1000"), 0);
        insert(e, "ref." + FiW3Bank.VIRTUAL_ACCOUNT, "VA7700456", "ACTIVE", m("customer", c, "companyCode", "1000"), 0);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.va3.propose("BS-1")).getMessage().contains("switched off"));
        e.on(FiW3Bank.CFG_VIRTUAL);
        Map<String, Object> p = e.va3.propose("BS-1");
        assertEquals(1, ((List<?>) p.get("matched")).size()); assertEquals(2, ((List<?>) p.get("unmatched")).size());
        Map<String, Object> r = e.va3.createReceipts("BS-1", e.engine, e.user);
        assertEquals(1, ((List<?>) r.get("created")).size());
        Doc rec = e.find(FiDocTypes.CUSTRECEIPT, (String) ((List<?>) r.get("created")).get(0));
        assertEquals("DRAFT", rec.status()); assertEquals(50_000L, rec.amount());
        assertEquals(0, ((List<?>) e.va3.createReceipts("BS-1", e.engine, e.user).get("created")).size(), "once only");
    }
}
