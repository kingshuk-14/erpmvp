package com.alphaxine.alphavyne.platform.calendar.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CalendarPermissions implements PermissionProvider {
    public static final String USE = "calendar.calendar.use";

    @Override public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new CalendarTypes(), new PermissionDef(USE, "Read calendars: holidays, working days and the calendar file (ICS)"));
    }
}
