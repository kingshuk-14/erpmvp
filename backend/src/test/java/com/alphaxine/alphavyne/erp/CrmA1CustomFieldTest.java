package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CRM-009: custom fields defined by an administrator are validated by type, picklist and required flag; a type without definitions is not served. */
class CrmA1CustomFieldTest {
    @Test
    void definedFieldsAreValidatedAndUnknownKeysRefused() {
        ErpEnv e = ErpEnv.inMemory();
        assertFalse(e.customFields.serves("crm", "LEAD"));
        e.refs.create("crm", CrmA1Types.PICKLIST, new ReferenceService.Change("IND", true, Map.of("name", "Industry", "values", "Health\nEducation")), e.user);
        e.refs.create("crm", CrmA1Types.CUSTOM_FIELD, new ReferenceService.Change("INDUSTRY", true, Map.of("name", "Industry", "module", "crm", "docKind", "LEAD", "fieldType", "PICKLIST", "required", true, "picklist", "IND")), e.user);
        e.refs.create("crm", CrmA1Types.CUSTOM_FIELD, new ReferenceService.Change("HEADCOUNT", true, Map.of("name", "Headcount", "module", "crm", "docKind", "LEAD", "fieldType", "NUMBER")), e.user);
        assertTrue(e.customFields.serves("crm", "LEAD"));
        assertFalse(e.customFields.serves("crm", "CONTACT"));
        List<String> errs = new ArrayList<>();
        assertEquals(Map.of("INDUSTRY", "Health", "HEADCOUNT", 40L), e.customFields.clean("crm", "LEAD", Map.of("INDUSTRY", "Health", "HEADCOUNT", "40"), errs));
        assertTrue(errs.isEmpty());
        e.customFields.clean("crm", "LEAD", Map.of("HEADCOUNT", "many", "OTHER", "x"), errs);
        assertEquals(3, errs.size(), errs.toString());
        errs.clear();
        e.customFields.clean("crm", "LEAD", Map.of("INDUSTRY", "Mining"), errs);
        assertEquals(1, errs.size());
    }
}
