package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.internal.service.MmW3Service;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W3 switches of Materials. All off (or blank / 0 = none) by default. */
@Component
public class MmW3Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(MmW3.CFG_NUMBERS, ValueType.BOOLEAN, "Number ranges per document type, company code and fiscal year (MM-022): the kinds in mm.numbers.kinds take their number from the platform range MMR_<KIND> of the company code and fiscal year; a missing range is refused. Off by default.", false),
                new ConfigKeySpec(MmW3.CFG_NUMBER_KINDS, ValueType.STRING, "Document kinds numbered by range (MM-022), comma separated, for example PR,PO,GR,IV. Blank = none.", ""),
                new ConfigKeySpec(MmW3.CFG_OUTLINE, ValueType.BOOLEAN, "Outline agreements (MM-037): value and quantity contracts; a purchase order that names one is checked against its validity, vendor, target and agreed prices. Off by default.", false),
                new ConfigKeySpec(MmW3.CFG_REMIND, ValueType.BOOLEAN, "Reminders and escalation for documents waiting for approval (MM-097, MM-033): the job mm-approval-reminders (alphavyne.jobs.names) publishes mm.approval.pending and mm.approval.escalated. Off by default.", false),
                new ConfigKeySpec(MmW3.CFG_REMIND_COMPANY, ValueType.STRING, "Company code the approval reminder job runs for (one company code). Blank = the job does nothing.", ""),
                new ConfigKeySpec(MmW3.CFG_REMIND_HOURS, ValueType.NUMBER, "Hours a document waits for approval before the first reminder (0 = no reminder).", 0),
                new ConfigKeySpec(MmW3.CFG_ESCALATE_HOURS, ValueType.NUMBER, "Hours a document waits for approval before it is escalated (0 = no escalation).", 0),
                new ConfigKeySpec(MmW3.CFG_CATMOVE, ValueType.BOOLEAN, "Catalogue movements (MM-046, 047, 048, 053, 054, 068): return to vendor, free receipt, scrap, transfer posting by movement type. Needs the Finance business event of the movement type (approval A-2230); without it the movement is refused before stock moves. Off by default.", false),
                new ConfigKeySpec(MmW3.CFG_REVAL, ValueType.BOOLEAN, "Revaluation and valuation provisions (MM-066, 067, 069): price changes with the value difference posted, provisions for obsolete stock. Needs the Finance event in mm.revaluation.event (approval A-2231). Off by default.", false),
                new ConfigKeySpec(MmW3Service.CFG_REVAL_EVENT, ValueType.STRING, "Finance business event posted by a revaluation document (blank = none; the document is then refused). Finance must hold its template and account determination.", ""),
                new ConfigKeySpec(MmW3.CFG_LANDED, ValueType.BOOLEAN, "Landed cost (MM-071, 078): freight, duty and insurance allocated over the lines of a goods receipt and capitalised. Needs the Finance event in mm.landedcost.event (approval A-2232). Off by default.", false),
                new ConfigKeySpec(MmW3.CFG_GRIR_LOAD, ValueType.BOOLEAN, "Opening load of open GR/IR balances (MM-099, approval A-1765): one opening-balance document that credits the GR/IR account and debits the offset account named below. Off by default; not to be switched on before the owner has decided the cut-over accounts.", false),
                new ConfigKeySpec(MmW3.CFG_GRIR_ACCOUNT, ValueType.STRING, "GR/IR clearing account that the opening load credits (blank = none; the load is then refused).", ""),
                new ConfigKeySpec(MmW3.CFG_GRIR_OFFSET, ValueType.STRING, "Account that the opening load debits, normally the migration clearing account (blank = none; the load is then refused).", ""),
                new ConfigKeySpec(MmW3Service.CFG_LANDED_EVENT, ValueType.STRING, "Finance business event posted by a landed cost document (blank = none; the document is then refused).", ""));
    }
}
