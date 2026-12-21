package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Permissions of the TDS mechanism that are not document-type permissions. {@code fi.tds.manage}, {@code fi.tds.writeoff} and {@code fi.custreceipt.unapply} are declared through the
 * transitions that use them (see RecordPermissions). The write-off permission is a separate permission and is never implied by manage.
 */
@Component
public class FiTdsPermissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(FiTds.P_READ, "View the TDS register, positions, exceptions and the Form 26AS match view"),
                new PermissionDef(FiTds.P_CODE_IMPORT, "Data migration: import the signed TDS code table from a CSV (also needs migration.import.*)"),
                new PermissionDef(FiTds.P_PARTY_IMPORT, "Data migration: import the TDS code, TAN and PAN of vendors and customers from a CSV (also needs migration.import.*)"));
    }
}
