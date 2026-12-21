package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW3Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Eligibility rules of statutory and special leave types (HCM-041): gender, minimum service, most requests over a career, most days in one request. Every figure is entered by the company on the leave type; none ships. Off unless hcm.leave.special_types_enabled. */
final class SpecialLeave {
    private SpecialLeave() {}

    static void check(HcmCore core, Doc leaveType, Doc emp, Doc request) {
        if (!core.config().bool(HcmW3Config.SPECIAL_LEAVE, null)) return;
        List<String> errors = new ArrayList<>();
        Doc lt = leaveType;
        String gender = Data.str(lt.data(), "eligibleGender");
        if (gender != null && !gender.isBlank() && !gender.equals(Data.str(emp.data(), "gender"))) errors.add(lt.number() + " is not available for this employee (the record does not show the required self-declared gender).");
        LocalDate from = LocalDate.parse(Data.str(request.data(), "fromDate")), to = LocalDate.parse(Data.str(request.data(), "toDate"));
        long minService = lt.data().get("minServiceDays") == null ? 0 : Data.lng(lt.data(), "minServiceDays");
        String joined = Data.str(emp.data(), "joiningDate");
        if (minService > 0 && joined != null && ChronoUnit.DAYS.between(LocalDate.parse(joined), from) < minService) errors.add(lt.number() + " needs " + minService + " days of service before the first day of leave.");
        long maxDays = lt.data().get("maxDaysPerRequest") == null ? 0 : Data.lng(lt.data(), "maxDaysPerRequest");
        if (maxDays > 0 && ChronoUnit.DAYS.between(from, to) + 1 > maxDays) errors.add(lt.number() + " allows at most " + maxDays + " days in one request.");
        long maxTimes = lt.data().get("maxTimesInCareer") == null ? 0 : Data.lng(lt.data(), "maxTimesInCareer");
        if (maxTimes > 0) {
            long used = core.byField(HcmDocTypes.LEAVE, "employee", emp.number()).stream().filter(o -> !o.number().equals(request.number()) && lt.number().equals(Data.str(o.data(), "leaveType")) && List.of("SUBMITTED", "APPROVED").contains(o.status())).count();
            if (used >= maxTimes) errors.add(lt.number() + " can be taken " + maxTimes + " time(s) in a career; " + used + " request(s) already exist.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }
}
