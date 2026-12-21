package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 3 Finance, bank payment files (FI-063). File generation only: the file for a posted payment run is built from a configured format (an ISO 20022 pain.001 message, or a delimited layout from a template) and
 * handed to the user to upload to the bank. There is no host-to-host connection. Every bank-specific detail is configuration (FI_PAYFILE_FORMAT); none ships. Default off.
 */
public final class FiW3Bank {
    private FiW3Bank() {}

    public static final String FORMAT = "FI_PAYFILE_FORMAT", FILE = "PAYFILE";
    public static final String CFG_PAYFILE = "fi.bank.payfile.enabled";
    /** FI-090: virtual accounts of customers and the receipts proposed from a bank statement. */
    public static final String VIRTUAL_ACCOUNT = "FI_VIRTUAL_ACCOUNT", VA_MATCH = "VAMATCH", CFG_VIRTUAL = "fi.bank.virtual_accounts.enabled", P_VIRTUAL = "fi.virtualaccount.run";
    public static final String P_PAYFILE_GENERATE = "fi.payfile.generate", P_PAYFILE_READ = "fi.payfile.read", P_PAYFILE_STATUS = "fi.payfile.status";
    public static final List<String> PLACEHOLDERS = List.of("seq", "endToEnd", "name", "account", "ifsc", "bic", "amount", "currency", "date", "reference", "vendor", "bank", "count", "total");

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_VIRTUAL, "Match the credits of a bank statement to customers by virtual account and create draft customer receipts for them (nothing is posted or applied)"),
                new PermissionDef(P_PAYFILE_GENERATE, "Generate the bank payment file of a posted payment run from a configured format (file only; the user uploads it to the bank)"),
                new PermissionDef(P_PAYFILE_READ, "View and download generated bank payment files"),
                new PermissionDef(P_PAYFILE_STATUS, "Record the bank's status report (accepted or rejected) against the payments of a generated file"));
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("fi", VIRTUAL_ACCOUNT, "Virtual account of a customer (FI-090): the account number the bank gives for one customer; a credit on the bank statement that carries it in the reference or description belongs to that customer. None ship",
                        List.of(new Field("customer", "Customer (business partner number)", Type.TEXT, true), new Field("companyCode", "Company code", Type.TEXT, true), new Field("bankAccount", "Bank account of the statement it arrives on (blank = any)", Type.TEXT, false)), "virtualaccounts"),
                new RefKind("fi", FORMAT, "Bank payment file format (FI-063): PAIN001 builds an ISO 20022 customer credit transfer message; DELIMITED fills the header and line templates with {seq} {endToEnd} {name} {account} {ifsc} {bic} {amount} {currency} {date} {reference} {vendor} {bank} {count} {total}. "
                + "The debit account, the payment mode and the amount limits are the bank's and yours; none ship",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("fileType", "PAIN001 or DELIMITED", Type.TEXT, true), new Field("paymentMode", "Payment mode written to the file (for example NEFT, RTGS, IMPS)", Type.TEXT, true),
                        new Field("companyCode", "Company code", Type.TEXT, true), new Field("debtorName", "Name of the paying company as the bank knows it", Type.TEXT, true), new Field("debtorAccount", "Debit account number", Type.TEXT, true),
                        new Field("debtorBic", "Debit bank BIC or IFSC", Type.TEXT, false), new Field("minAmount", "Smallest payment the mode accepts, minor units (0 = no limit)", Type.MONEY, false), new Field("maxAmount", "Largest payment the mode accepts, minor units (0 = no limit)", Type.MONEY, false),
                        new Field("amountDecimals", "Decimal places of the amount in the file (2 when blank)", Type.NUMBER, false), new Field("headerTemplate", "DELIMITED: header line", Type.TEXT, false), new Field("lineTemplate", "DELIMITED: one line per payment", Type.TEXT, false),
                        new Field("footerTemplate", "DELIMITED: trailer line", Type.TEXT, false), new Field("schemaVersion", "PAIN001: message identifier, for example pain.001.001.03", Type.TEXT, false)), "payfileformats"));
    }
}
