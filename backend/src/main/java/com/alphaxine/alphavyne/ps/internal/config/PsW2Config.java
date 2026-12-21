package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.ps.api.PsW2;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave 2 switches of the Project System; all default to the behaviour before the wave. */
@Component
public class PsW2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PsW2.CFG_SES_ENABLED, ValueType.BOOLEAN, "Projects (PS-051): service entry sheets of external staff or subcontractors can be created, approved and booked. Booking needs Materials Management to provide a service receipt booker; without it the sheet stays approved. Off (default): refused.", false),
                new ConfigKeySpec(PsW2.CFG_DAY_HOURS_MILLI, ValueType.NUMBER, "Projects (PS-049): hours per working day (in thousandths) an employee can be assigned in total; the assignment report lists the days above it. NOT set by the product: 0 = not checked.", 0L),
                new ConfigKeySpec(PsW2.CFG_ASSIGN_ENFORCE, ValueType.BOOLEAN, "Projects (PS-049): refuse an assignment that puts an employee over ps.assignment.day_hours_milli on any working day (needs that value). Off (default): overlaps are only reported.", false),
                new ConfigKeySpec(PsW2.CFG_CONTRACT_MATCH_PLAN, ValueType.BOOLEAN, "Projects (PS-061): a customer contract that names a billing plan can be activated only when its value equals the contract value of that plan. Off (default): not compared; the contract link report shows the difference.", false),
                new ConfigKeySpec(PsW2.CFG_DOC_SINGLE_RELEASED, ValueType.BOOLEAN, "Projects (PS-050): a document title of a project or WBS element has at most one RELEASED version; releasing a new one needs the earlier one OBSOLETE first. Off (default): not checked.", false),
                new ConfigKeySpec(PsW2.CFG_ACTIVITY_TYPE_REQUIRED, ValueType.BOOLEAN, "Projects (PS-006): a network activity with planned cost or hours must name its activity type. Off (default): the type is optional.", false));
    }
}
