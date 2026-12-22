package com.practiceprod.problems.lab;

import java.util.List;

/**
 * Result of one lab run, shown side by side (broken vs fixed) on the Lab page.
 *
 * @param ok      true when the run shows the problem solved (no oversell, within the limit, fast...)
 * @param summary one sentence that explains the numbers
 */
public record LabRun(String problem, String mode, boolean ok, String summary, List<Metric> metrics) {

    public record Metric(String label, String value) {}

    public static Metric metric(String label, Object value) {
        return new Metric(label, String.valueOf(value));
    }
}
