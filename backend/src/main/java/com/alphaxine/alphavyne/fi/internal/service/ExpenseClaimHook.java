package com.alphaxine.alphavyne.fi.internal.service;

import static com.alphaxine.alphavyne.fi.api.FiA2Pay.*;

import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Employee expense claims (A-1302): submit, approve (never by the claimant or the person who typed it), book (expense vs employee payable, account by determination per category, cost object to the
 * ledger dimensions), reimburse. The employee comes from HR through {@link EmployeeDirectory}; no employee bank data is held (approval A-344), so the reimbursement records a payment reference only.
 * Per-line limits and receipt thresholds are data of the category. Everything is refused while fi.ap.expense.enabled is off.
 */
@Component
public class ExpenseClaimHook implements DocHook {
    private final PayablesControls controls;
    private final PostingApi posting;
    private final RecordStores stores;
    private final OrgDirectory org;
    private final ConfigApi config;
    private final List<EmployeeDirectory> directories;
    private final Clock clock;

    public ExpenseClaimHook(PayablesControls controls, PostingApi posting, RecordStores stores, OrgDirectory org, ConfigApi config, List<EmployeeDirectory> directories, Clock clock) {
        this.controls = controls; this.posting = posting; this.stores = stores; this.org = org; this.config = config; this.directories = directories == null ? List.of() : directories; this.clock = clock;
    }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return EXPENSE_CLAIM; }

    private EmployeeDirectory.Employee employee(String number) {
        if (directories.isEmpty()) throw new PlatformException.Invalid("The HR employee directory is not available; expense claims are refused (fail closed).");
        return directories.stream().map(x -> x.find(number)).filter(java.util.Optional::isPresent).map(java.util.Optional::get).findFirst().orElseThrow(() -> new PlatformException.Invalid("Employee " + number + " does not exist in HR."));
    }

    /** Policy of the categories: line limit and receipt threshold. Returns every problem. */
    private List<String> policy(Doc d, boolean atSubmission) {
        List<String> errors = new ArrayList<>();
        long maxAge = config.number(CFG_CLAIM_MAX_AGE, d.companyCode());
        int n = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            n++;
            long amount = Data.lng(l, "amount");
            if (amount <= 0) errors.add("Line " + n + ": the amount must be positive.");
            LocalDate day = LocalDate.parse(Data.str(l, "expenseDate"));
            if (day.isAfter(d.docDate())) errors.add("Line " + n + ": the expense date is after the claim date.");
            if (atSubmission && maxAge > 0 && ChronoUnit.DAYS.between(day, LocalDate.now(clock)) > maxAge) errors.add("Line " + n + ": the expense is older than " + maxAge + " days (" + CFG_CLAIM_MAX_AGE + ").");
            if (Data.str(l, "wbs") != null && Data.str(l, "project") == null) errors.add("Line " + n + ": a WBS element needs its project.");
            Doc cat = stores.of("fi").find("ref." + CLAIM_CATEGORY, String.valueOf(Data.str(l, "category")).toUpperCase(java.util.Locale.ROOT)).orElse(null);
            if (cat != null) {
                long max = Data.lng(cat.data(), "maxAmount"), rcpt = Data.lng(cat.data(), "receiptAbove");
                if (max > 0 && amount > max) errors.add("Line " + n + ": " + amount + " is above the limit " + max + " of category " + cat.number() + ".");
                if (cat.data().get("receiptAbove") != null && amount > rcpt && Data.str(l, "receiptRef") == null) errors.add("Line " + n + ": a receipt reference is required above " + rcpt + " for category " + cat.number() + ".");
            }
        }
        return errors;
    }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String company = d.companyCode();
        controls.require(CFG_CLAIM, company, "Employee expense claims");
        String local = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up."));
        List<String> errors = new ArrayList<>();
        if (!local.equals(d.currency())) errors.add("Expense claims are in the company currency " + local + ".");
        EmployeeDirectory.Employee e = employee(Data.str(d.data(), "employee"));
        if (!e.active()) errors.add("Employee " + e.number() + " is not active.");
        if (e.companyCode() != null && !e.companyCode().equals(company)) errors.add("Employee " + e.number() + " belongs to company code " + e.companyCode() + ".");
        errors.addAll(policy(d, false));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withAmount(Data.lines(d.data()).stream().mapToLong(l -> Data.lng(l, "amount")).sum());
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        String company = d.companyCode();
        controls.require(CFG_CLAIM, company, "Employee expense claims");
        switch (action) {
            case "submit" -> {
                List<String> errors = policy(d, true);
                if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
                return d.put("submittedBy", by.username());
            }
            case "approve" -> {
                EmployeeDirectory.Employee e = employee(Data.str(d.data(), "employee"));
                if (by.username().equals(e.userName())) throw new PlatformException.Forbidden("An employee cannot approve their own expense claim.");
                if (by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The person who typed the claim cannot approve it.");
                return d.put("approvedBy", by.username());
            }
            case "reject" -> { return d.put("rejectReason", Data.str(params, "reason")); }
            case "post" -> { return book(d, by); }
            case "pay" -> { return pay(d, params, by); }
            case "cancel" -> {
                if ("POSTED".equals(d.status())) {
                    posting.reverse(new ReversalRequest(company, Data.str(d.data(), "fiNumber"), LocalDate.now(clock), "Expense claim " + d.number() + " cancelled", "fi", by.username()));
                    return d.put("reversed", true);
                }
                return d;
            }
            default -> { return d; }
        }
    }

    private Doc book(Doc d, Principal by) {
        List<PostingRequest.Item> items = new ArrayList<>();
        long total = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            String project = Data.str(l, "project");
            LineDimensions dims = LineDimensions.of(Data.str(l, "costCentre"), null, null, project, LineDimensions.qualifiedWbs(project, Data.str(l, "wbs")));
            items.add(new PostingRequest.Item("NET", Data.lng(l, "amount"), Map.of("materialGroup", Data.str(l, "category")), Data.str(l, "description") == null ? Data.str(l, "category") : Data.str(l, "description"), dims));
            total += Data.lng(l, "amount");
        }
        items.add(new PostingRequest.Item("GROSS", total));
        PostingResult r = posting.post(new PostingRequest(EV_CLAIM_BOOK, d.companyCode(), d.docDate(), d.currency(), "fi", SRC_CLAIM, d.number(), null,
                "Expense claim " + d.number() + " of employee " + Data.str(d.data(), "employee"), d.number(), Map.of(), items, List.of(), by.username()));
        return d.put("fiNumber", r.documentNumber());
    }

    private Doc pay(Doc d, Map<String, Object> params, Principal by) {
        String ref = Data.str(params, "paymentReference");
        if (ref == null) throw new PlatformException.Invalid("A payment reference is required.");
        LocalDate date = Data.str(params, "payDate") == null ? LocalDate.now(clock) : LocalDate.parse(Data.str(params, "payDate"));
        PostingResult r = posting.post(new PostingRequest(EV_REIMBURSEMENT, d.companyCode(), date, d.currency(), "fi", SRC_CLAIM_PAY, d.number(), null,
                "Reimbursement of expense claim " + d.number(), ref, Map.of(), List.of(new PostingRequest.Item("AMOUNT", d.amount())), List.of(), by.username()));
        return d.put("payFiNumber", r.documentNumber()).put("paymentReference", ref).put("paidBy", by.username()).put("paidOn", date.toString());
    }
}
