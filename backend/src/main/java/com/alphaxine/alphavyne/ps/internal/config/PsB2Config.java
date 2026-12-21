package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.ps.api.PsB2;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B2 switches of the Project System; all default to the behaviour before the wave. */
@Component
public class PsB2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PsB2.CFG_HIERARCHY, ValueType.BOOLEAN, "Projects (PS-011): a project may name a parent project (programme); the parent must exist, be in the same company code and not create a cycle. Off (default): the parent field is refused", false),
                new ConfigKeySpec(PsB2.CFG_HIERARCHY_DEPTH, ValueType.NUMBER, "Projects (PS-011): the deepest level of projects in a programme (the top project is level 1). NOT set by the product: 0 = no limit", 0L),
                new ConfigKeySpec(PsB2.CFG_VERSIONS, ValueType.BOOLEAN, "Projects (PS-010): planning and simulation versions of a project can be created and compared with the live project. A version never changes the project. Off (default): refused", false));
    }
}
