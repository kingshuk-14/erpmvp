package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 1 Finance switches. All off (or 0 = not set) by default; no number ships. */
@Component
public class FiW1ConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        List<ConfigKeySpec> k = new ArrayList<>();
        k.add(new ConfigKeySpec(FiW1.CFG_BANK_GL_ITEMS, ValueType.BOOLEAN, "Bank reconciliation (FI-095): statement lines are also matched to G/L postings on the bank account that no receipt or payment run explains (single posting, or a group the line text names), and a line can be cleared against several items by hand. Nothing is posted. Off by default.", false));
        k.add(new ConfigKeySpec(FiW1.CFG_REPORT_SCHEDULE, ValueType.BOOLEAN, "Scheduled reports (FI-140, CO-064): the job fi-report-schedule e-mails the reports named in the active report schedules of the company as CSV, once per schedule and month. Also needs mail.enabled and the job name in alphavyne.jobs.names. Off by default.", false));
        k.add(new ConfigKeySpec(FiW1.CFG_JOURNAL_COPY, ValueType.BOOLEAN, "Copy of a posted journal (FI-032): the draft of a new journal with the lines of a posted entry (same accounts, amounts, dimensions), or its mirror image, for a new date. It is a draft for the journal screen: nothing is posted and the posting controls apply when it is. Off by default.", false));
        k.add(new ConfigKeySpec(FiW1.CFG_CASH_RULES, ValueType.STRING, "Cash application rules (FI-080): the rules that propose open items for a customer receipt, comma separated: EXACT_AMOUNT, REFERENCE_MENTIONS_DOCUMENT, OLDEST_FIRST, WITHIN_TOLERANCE. Blank (default) = the three rules that exist today. Automatic application (fi.ar.auto_apply) still needs one unambiguous high-confidence proposal.", ""));
        k.add(new ConfigKeySpec(FiW1.CFG_CASH_TOLERANCE, ValueType.NUMBER, "Cash application tolerance (FI-080), minor units: with a value above 0 an open invoice whose amount differs from the receipt by at most this much is proposed (rule WITHIN_TOLERANCE, medium confidence, never applied automatically). 0 (default): off.", 0L));
        k.add(new ConfigKeySpec(FiW1.CFG_ACCOUNT_CONTROL, ValueType.BOOLEAN, "Account control (FI-019): a posting to an account that has an active ACCOUNT_CONTROL record (blocked for posting, marked for deletion) is refused. System documents (opening balances and their reversals, year-end closing) are exempt. Off by default: the records are only data.", false));
        return k;
    }
}
