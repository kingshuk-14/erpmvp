package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.co.api.PayrollCostSource;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Gives Controlling the result lines of a POSTED Human Capital payroll run (CO-069). It lives in the wiring package because Controlling cannot import Human Capital. It reads the run and its pay group
 * as records and changes nothing; with no payroll engine installed no run can be calculated or posted, so it finds nothing.
 */
@Component
public class HcmPayrollCostSource implements PayrollCostSource {
    private final RecordStores stores;

    public HcmPayrollCostSource(RecordStores stores) { this.stores = stores; }

    @SuppressWarnings("unchecked")
    @Override
    public Optional<Run> postedRun(String payRun) {
        if (payRun == null || payRun.isBlank()) return Optional.empty();
        Doc d = stores.of("hcm").find(HcmDocTypes.PAYRUN, payRun.trim()).orElse(null);
        if (d == null || !"POSTED".equals(d.status())) return Optional.empty();
        Doc g = stores.of("hcm").find("ref." + HcmDocTypes.R_PAY_GROUP, Data.str(d.data(), "payGroup") == null ? "" : Data.str(d.data(), "payGroup")).orElse(null);
        if (g == null) return Optional.empty();
        List<Line> lines = new ArrayList<>();
        if (d.data().get("results") instanceof List<?> l) for (Object o : l) { Map<String, Object> r = (Map<String, Object>) o; lines.add(new Line(Data.str(r, "employee"), Data.str(r, "costCentre"), Data.str(r, "component"), Data.lng(r, "amount"))); }
        String end = Data.str(d.data(), "periodEnd");
        return Optional.of(new Run(d.number(), Data.str(g.data(), "companyCode"), Data.str(g.data(), "currency"), end == null ? null : LocalDate.parse(end), lines));
    }
}
