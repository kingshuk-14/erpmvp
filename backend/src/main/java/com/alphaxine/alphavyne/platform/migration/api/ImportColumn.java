package com.alphaxine.alphavyne.platform.migration.api;

/**
 * One column of an importer's CSV template.
 *
 * @param name        header name in the template (camelCase, the name the importer reads)
 * @param label       human label for the mapping screen
 * @param required    the importer rejects a row whose value is empty
 * @param description what to enter, including formats (dates are YYYY-MM-DD, amounts are in major units such as 1234.56)
 * @param example     a fictional example value for the downloadable template
 */
public record ImportColumn(String name, String label, boolean required, String description, String example) {
    public static ImportColumn req(String name, String label, String description, String example) { return new ImportColumn(name, label, true, description, example); }

    public static ImportColumn opt(String name, String label, String description, String example) { return new ImportColumn(name, label, false, description, example); }
}
