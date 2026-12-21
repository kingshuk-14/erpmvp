package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;

/** Compensation structure (pay grades, salary), review cycles with budget-guided worksheets, and equity awards. No payroll and no statutory content (docs/APPROVALS_REQUIRED.md A-20, A-24). */
final class HcmRewardTypes {
    private HcmRewardTypes() {}

    static List<DocType> docTypes() {
        DocType salary = base(SALARY, "Salary record", "SL").statuses("ACTIVE", "SUPERSEDED").initial("ACTIVE").editable().currency("currency").amount("annualBase")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(date("effectiveDate", "Effective date", true)).field(Field.ref("payGrade", "Pay grade", true, R_PAY_GRADE)).field(money("annualBase", "Annual base salary", true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(Field.enumOf("reason", "Reason", true, "HIRE", "MERIT", "PROMOTION", "ADJUSTMENT")).build();
        DocType ccycle = base(CCYCLE, "Compensation cycle", "CC").statuses("DRAFT", "OPEN", "CLOSED", "APPLIED").editable("DRAFT").company("companyCode").currency("currency")
                .field(text("name", "Name", true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(num("meritBudgetBps", "Merit budget in basis points of covered base pay (300 = 3%)", true))
                .field(money("bonusBudget", "Bonus budget (company total)", false)).field(date("effectiveDate", "Increases effective", true))
                .transition(t("open", "Open (creates a worksheet per employee)", s("DRAFT"), "OPEN", "hcm.ccycle.manage")).transition(t("close", "Close planning", s("OPEN"), "CLOSED", "hcm.ccycle.manage"))
                .transition(t("apply", "Apply approved plans to salary records", s("CLOSED"), "APPLIED", "hcm.ccycle.apply")).build();
        DocType plan = base(CPLAN, "Compensation plan (worksheet)", "CP").statuses("DRAFT", "SUBMITTED", "APPROVED", "REJECTED", "APPLIED").editable("DRAFT", "REJECTED").currency("currency").amount("proposedBase")
                .field(Field.doc("cycle", "Cycle", true, CCYCLE)).field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(num("meritBps", "Merit increase in basis points (250 = 2.5%)", false)).field(money("bonus", "Bonus", false))
                .field(Field.ref("promotionGrade", "Promotion to pay grade", false, R_PAY_GRADE)).field(text("justification", "Justification", false))
                .transition(t("submit", "Submit", s("DRAFT", "REJECTED"), "SUBMITTED", "hcm.cplan.submit")).transition(ta("approve", "Approve", s("SUBMITTED"), "APPROVED", "hcm.cplan.approve"))
                .transition(t("reject", "Send back", s("SUBMITTED"), "REJECTED", "hcm.cplan.approve", text("reason", "Reason", true))).build();
        DocType equity = base(EQUITY, "Equity award", "EQ").statuses("GRANTED", "FORFEITED", "CLOSED").initial("GRANTED").editable("GRANTED").currency("currency")
                .field(Field.doc("employee", "Employee", true, EMPLOYEE)).field(Field.enumOf("awardType", "Type", true, "RSU", "OPTION")).field(date("grantDate", "Grant date", true)).field(num("units", "Units granted", true))
                .field(money("strikePrice", "Strike price per unit (options)", false)).field(new Field("currency", "Currency", Type.CURRENCY, false)).line(date("vestDate", "Vests on", true)).line(num("vestUnits", "Units", true))
                .transition(t("forfeit", "Forfeit unvested units", s("GRANTED"), "FORFEITED", "hcm.equity.manage", text("reason", "Reason", true))).transition(t("close", "Close", s("GRANTED"), "CLOSED", "hcm.equity.manage")).build();
        return List.of(salary, ccycle, plan, equity);
    }

    static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, R_PAY_GRADE, "Pay grades (salary ranges)", List.of(text("name", "Name", true), new Field("currency", "Currency", Type.CURRENCY, true), money("minSalary", "Annual minimum", true), money("maxSalary", "Annual maximum", true), money("midSalary", "Midpoint for the compa-ratio (blank = halfway between minimum and maximum)", false)), "paygrade"));
    }

    static List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(R_PAY_GRADE, "G1", Map.of("name", "Grade 1 (demo range, not market data)", "currency", "INR", "minSalary", 30_000_000L, "maxSalary", 60_000_000L)),
                new RefSeed(R_PAY_GRADE, "G2", Map.of("name", "Grade 2 (demo range, not market data)", "currency", "INR", "minSalary", 50_000_000L, "maxSalary", 120_000_000L)));
    }
}
