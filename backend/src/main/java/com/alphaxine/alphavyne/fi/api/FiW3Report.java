package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 3 Finance, statutory reporting and retention: statements of changes in equity (FI-134), registers and clause-wise extracts (FI-165, FI-166), the archive manifest (FI-147) and imports of 26AS and GST history
 * (FI-158). The code knows no clause, no schedule, no retention period and no related party: they are rows of configuration that the finance owner and the CA fill in. Report only; nothing is posted or filed.
 */
public final class FiW3Report {
    private FiW3Report() {}

    public static final String REGISTER = "FI_REGISTER", EQUITY_COMPONENT = "FI_EQUITY_COMPONENT", MANIFEST = "ARCHIVEMANIFEST", AS26 = "FI_TDS_26AS", GST_HISTORY = "FI_GST_HISTORY";
    public static final String MAIL_TEMPLATE = "FI_MAIL_TEMPLATE", CFG_MAIL = "fi.mail.enabled", P_MAIL_SEND = "fi.mail.send";
    public static final String CFG_REPORTS = "fi.disclosure.enabled", CFG_RETENTION_YEARS = "fi.archive.retention_years", CFG_ARCHIVE = "fi.archive.enabled";
    public static final String P_REGISTER = "fi.disclosure.register", P_EQUITY = "fi.disclosure.equity", P_ARCHIVE_CREATE = "fi.archive.create", P_ARCHIVE_VERIFY = "fi.archive.verify";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_MAIL_SEND, "Send a Finance document to a customer or vendor by e-mail from a configured template (a person presses send; the mail channel must be on)"),
                new PermissionDef(P_REGISTER, "Run a configured register or clause-wise extract (related parties, loans and investments, director payments, any account or partner list) over the ledger"),
                new PermissionDef(P_EQUITY, "View the statement of changes in equity from the configured equity components"),
                new PermissionDef(P_ARCHIVE_CREATE, "Write the archive manifest of a closed fiscal year (counts, hash-chain head and a digest of the entries)"),
                new PermissionDef(P_ARCHIVE_VERIFY, "Check the ledger of a fiscal year against its archive manifest"));
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("fi", MAIL_TEMPLATE, "E-mail template for a Finance document (FI-153): subject and text with {number}, {kind}, {partner}, {amount}, {currency}, {date}, {company}. The wording is yours; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("documentKind", "Kind of Finance record it is for (for example PAYRUN, CUSTRECEIPT; blank = any)", Type.TEXT, false), new Field("subject", "Subject", Type.TEXT, true),
                                new Field("body", "Text", Type.TEXTAREA, true)), "mailtemplates"),
                new RefKind("fi", REGISTER, "Register or clause-wise extract (FI-165, FI-166): which accounts and which business partners make up a register (related-party transactions, loans and investments, director payments, a tax-audit clause). "
                        + "The clause text and the choice of accounts and partners are the CA's; none ship",
                        List.of(new Field("title", "Title", Type.TEXT, true), new Field("clause", "Clause, section or schedule it supports (text)", Type.TEXT, false), new Field("accounts", "Accounts (6 digits, separated by commas; blank = any)", Type.TEXT, false),
                                new Field("partners", "Business partner numbers, separated by commas (blank = any)", Type.TEXT, false), new Field("companyCode", "Company code (blank = every company)", Type.TEXT, false)), "registers"),
                new RefKind("fi", EQUITY_COMPONENT, "Component of the statement of changes in equity (FI-134): the equity accounts that make up share capital, a reserve, other comprehensive income or retained earnings. Exactly one RETAINED component takes the profit of the year. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("kind", "CAPITAL, RESERVE, OCI or RETAINED", Type.TEXT, true), new Field("accounts", "Equity accounts (6 digits, separated by commas)", Type.TEXT, true),
                                new Field("sort", "Order in the statement", Type.NUMBER, false), new Field("companyCode", "Company code (blank = every company)", Type.TEXT, false)), "equitycomponents"),
                new RefKind("fi", AS26, "History of tax deducted from the company as shown in Form 26AS (FI-158): one row per credit. Imported from the files of the tax portal; no figure ships",
                        List.of(new Field("deductorTan", "Deductor TAN", Type.TEXT, true), new Field("deductorName", "Deductor name", Type.TEXT, false), new Field("section", "Section", Type.TEXT, true), new Field("creditDate", "Date of credit", Type.DATE, true),
                                new Field("amountPaid", "Amount paid or credited, minor units", Type.MONEY, true), new Field("taxDeducted", "Tax deducted, minor units", Type.MONEY, true), new Field("assessmentYear", "Assessment year", Type.TEXT, false),
                                new Field("companyCode", "Company code", Type.TEXT, true)), "tdscredits"),
                new RefKind("fi", GST_HISTORY, "History of GST returns (FI-158): one row per return period and tax head. Imported from the portal's files; no figure ships",
                        List.of(new Field("gstin", "GSTIN", Type.TEXT, true), new Field("period", "Return period (YYYY-MM)", Type.TEXT, true), new Field("returnType", "Return (for example GSTR-1, GSTR-3B)", Type.TEXT, true), new Field("taxableValue", "Taxable value, minor units", Type.MONEY, false),
                                new Field("integratedTax", "Integrated tax, minor units", Type.MONEY, false), new Field("centralTax", "Central tax, minor units", Type.MONEY, false), new Field("stateTax", "State tax, minor units", Type.MONEY, false),
                                new Field("cess", "Cess, minor units", Type.MONEY, false), new Field("filedOn", "Filed on", Type.DATE, false), new Field("companyCode", "Company code", Type.TEXT, true)), "gsthistory"));
    }
}
