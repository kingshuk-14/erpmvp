package com.alphaxine.alphavyne.platform.migration.api;

import java.util.Map;

/** A row that a committed batch created, handed back to the importer when the batch is rolled back. */
public record CommittedRow(int number, String key, String ref, Map<String, String> values) {}
