package com.alphaxine.alphavyne.platform.migration.internal;

import com.alphaxine.alphavyne.platform.migration.api.CsvTable;
import java.util.List;

/** Thin alias of {@link CsvTable} (the parser moved to the api package so that other modules' reports can read and write the same CSV dialect). */
final class Csv {
    private Csv() {}

    static char delimiterOf(String s) { return CsvTable.delimiterOf(s); }

    static List<List<String>> parse(String csv) { return CsvTable.parse(csv); }

    static String norm(String h) { return CsvTable.norm(h); }

    static String cell(String v) { return CsvTable.cell(v); }

    static String line(List<String> cells) { return CsvTable.line(cells); }
}
