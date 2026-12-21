package com.alphaxine.alphavyne.platform.common.records;

import java.util.List;

/**
 * CSV writer for exports (PLATFORM-059): RFC 4180 quoting, CRLF line ends, a UTF-8 byte order mark so Excel reads non-ASCII text, and formula neutralising: a cell that starts with
 * = + - @ tab or carriage return gets a leading apostrophe so a spreadsheet never evaluates text typed by a user (CSV injection). Numbers produced by the system are written as given.
 */
public final class CsvOut {
    private CsvOut() {}

    public static String cell(Object v) {
        if (v == null) return "";
        String s = v instanceof Number || v instanceof Boolean ? String.valueOf(v) : String.valueOf(v);
        boolean number = v instanceof Number;
        if (!number && !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r") || s.contains(";")) s = "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    public static String write(List<String> header, List<List<Object>> rows) {
        StringBuilder sb = new StringBuilder("﻿");
        sb.append(String.join(",", header.stream().map(CsvOut::cell).toList())).append("\r\n");
        for (List<Object> r : rows) sb.append(String.join(",", r.stream().map(CsvOut::cell).toList())).append("\r\n");
        return sb.toString();
    }
}
