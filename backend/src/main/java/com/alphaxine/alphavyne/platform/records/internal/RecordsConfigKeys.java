package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class RecordsConfigKeys implements ConfigKeyProvider {
    public static final String EXPORT = "records.export.enabled", MAX_ROWS = "records.export.max_rows",
            MASKED = "records.rules.masked_fields", OWN_ROWS = "records.rules.own_rows", PATTERNS = "records.rules.field_patterns", SCOPE_FIELDS = "records.rules.scope_fields",
            EXTERNAL_NUMBERS = "records.rules.external_numbers", DISABLED_MODULES = "records.module.disabled", DUPLICATES = "records.rules.duplicate_keys", DUPLICATE_MODE = "records.duplicates.mode";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(EXPORT, ValueType.BOOLEAN, "Export button on document lists (CSV). A person can export exactly what the list shows them, never more; modules with their own visibility rules can refuse. Off = no export", false),
                new ConfigKeySpec(MAX_ROWS, ValueType.NUMBER, "Largest number of rows one CSV export returns (the file says when it was cut)", 5000L),
                new ConfigKeySpec(MASKED, ValueType.STRING_LIST, "Field masking (PLATFORM-006). One line per field: module.KIND|field|permission. The field shows *** to everyone without the permission (empty permission = to everyone). Example: hcm.EMPLOYEE|bankAccount|hcm.pii.read", List.of()),
                new ConfigKeySpec(OWN_ROWS, ValueType.STRING_LIST, "Own rows only (PLATFORM-007). module.KIND|field|permission: a user without the permission sees only documents whose field holds their login name (field @createdBy = the creator). Example: crm.LEAD|owner|crm.lead.read_all", List.of()),
                new ConfigKeySpec(PATTERNS, ValueType.STRING_LIST, "Field formats, optionally per country (PLATFORM-093). module.KIND|field|regular expression|message|whenField=value. Example: fi.VENDOR|taxId|[A-Z]{5}[0-9]{4}[A-Z]|PAN has the wrong format|country=IN", List.of()),
                new ConfigKeySpec(SCOPE_FIELDS, ValueType.STRING_LIST, "Fields that must lie inside the user's organisational scope (PLATFORM-003). module.KIND|field|SCOPE_TYPE, e.g. fi.JOURNAL|costCentre|COST_CENTRE (declare the type in iam.scope_types.extra)", List.of()),
                new ConfigKeySpec(EXTERNAL_NUMBERS, ValueType.STRING_LIST, "External number assignment (PLATFORM-038). module.KIND|field: when the field is filled on create its value becomes the document number (for legacy numbers); it must be unused. Empty field = system number", List.of()),
                new ConfigKeySpec(DISABLED_MODULES, ValueType.STRING_LIST, "Modules switched off for a company (PLATFORM-036); set per company code. New documents of a listed module are refused for that company; existing ones stay readable", List.of()),
                new ConfigKeySpec(DUPLICATES, ValueType.STRING_LIST, "Duplicate keys (PLATFORM-137). module.KIND|field1,field2: a new document with the same values as a live one is refused while records.duplicates.mode is block", List.of()),
                new ConfigKeySpec(DUPLICATE_MODE, ValueType.STRING, "off (default) or block: refuse documents that duplicate one of the keys in records.rules.duplicate_keys", "off"));
    }
}
