package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmB2.*;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave B2 actions and reports of Purchasing that are not document or configuration permissions. */
@Component
public class MmB2Permissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_PRCONVERT, "Convert approved purchase requisitions into collective draft orders by determined source"), new PermissionDef(P_B2REPORT, "View the purchasing reports (open orders, overdue deliveries, order history, spend)"),
                new PermissionDef(P_DUPLICATES, "View possible duplicate vendors"), new PermissionDef(P_KEYDATE, "View stock on a key date and the valuation summary"), new PermissionDef(P_HISTORY, "View the change history of materials and vendors"));
    }
}
