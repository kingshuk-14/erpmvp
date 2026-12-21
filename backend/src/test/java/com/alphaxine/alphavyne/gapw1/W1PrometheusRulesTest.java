package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The alert rules file only refers to gauges that BusinessMetrics really registers, and has an expression, severity and summary per rule. */
class W1PrometheusRulesTest {
    @Test void everyRuleUsesARegisteredGaugeAndIsComplete() throws Exception {
        String rules = Files.readString(Path.of("..", "deploy", "prometheus", "alphavyne-alerts.yml"));
        String metrics = Files.readString(Path.of("src/main/java/com/alphaxine/alphavyne/platform/ops/internal/BusinessMetrics.java"));
        Matcher m = Pattern.compile("expr:\\s*(alphavyne_[a-z_]+)").matcher(rules);
        int n = 0;
        while (m.find()) {
            n++;
            String gauge = m.group(1).replace('_', '.');
            assertTrue(metrics.contains("\"" + gauge + "\"") || metrics.contains("\"" + gauge.replace("alphavyne.indicators.", "alphavyne.indicators.") + "\""), "gauge not registered: " + gauge);
        }
        assertTrue(n >= 5, "rules found: " + n);
        assertTrue(rules.split("- alert:").length - 1 == n && rules.split("severity:").length - 1 == n && rules.split("summary:").length - 1 == n, "every rule has severity and summary");
        assertTrue(rules.contains("A-1209"), "the file says delivery is not decided here");
    }
}
