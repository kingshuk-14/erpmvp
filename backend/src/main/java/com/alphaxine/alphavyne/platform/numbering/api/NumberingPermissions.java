package com.alphaxine.alphavyne.platform.numbering.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class NumberingPermissions implements PermissionProvider {
    public static final String RANGE_READ = "numbering.range.read";
    public static final String RANGE_CREATE = "numbering.range.create";
    public static final String RANGE_UPDATE = "numbering.range.update";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(
                new PermissionDef(RANGE_READ, "View number ranges"),
                new PermissionDef(RANGE_CREATE, "Create number ranges"),
                new PermissionDef(RANGE_UPDATE, "Change number ranges (prefix/width only while unused; next value only upwards)"));
    }
}
