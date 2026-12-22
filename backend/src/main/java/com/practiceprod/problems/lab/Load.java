package com.practiceprod.problems.lab;

import lombok.extern.slf4j.Slf4j;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * Runs a task many times with a fixed number of threads (simulated concurrent users) and
 * measures each call. Used by the lab runs; k6 is still the tool for real HTTP load.
 */
@Slf4j
public final class Load {

    private Load() {}

    public record Result(int requests, int concurrency, long totalNanos, long[] sortedNanos, int errors) {

        public double p50() { return percentile(0.50); }

        public double p95() { return percentile(0.95); }

        /** in milliseconds */
        public double percentile(double p) {
            if (sortedNanos.length == 0) return 0;
            int i = (int) Math.ceil(p * sortedNanos.length) - 1;
            return sortedNanos[Math.max(0, Math.min(i, sortedNanos.length - 1))] / 1_000_000.0;
        }

        public double totalMillis() { return totalNanos / 1_000_000.0; }

        /** the usual latency lines: requests, p50, p95, total time */
        public List<LabRun.Metric> latencyMetrics() {
            List<LabRun.Metric> m = new ArrayList<>();
            m.add(LabRun.metric("Requests", requests + " (" + concurrency + " at a time)"));
            m.add(LabRun.metric("p50 latency", ms(p50())));
            m.add(LabRun.metric("p95 latency", ms(p95())));
            m.add(LabRun.metric("Total time", ms(totalMillis())));
            if (errors > 0) m.add(LabRun.metric("Errors", errors));
            return m;
        }
    }

    public static Result run(int requests, int concurrency, IntConsumer task) {
        long[] nanos = new long[requests];
        AtomicInteger errors = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        long start = System.nanoTime();
        try {
            List<Future<?>> futures = new ArrayList<>(requests);
            for (int i = 0; i < requests; i++) {
                int n = i;
                futures.add(pool.submit(() -> {
                    long t = System.nanoTime();
                    try {
                        task.accept(n);
                    } catch (RuntimeException e) {
                        errors.incrementAndGet();
                        log.warn("lab task {} failed: {}", n, e.toString());
                    } finally {
                        nanos[n] = System.nanoTime() - t;
                    }
                }));
            }
            for (Future<?> f : futures) f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } finally {
            pool.shutdownNow();
        }
        long total = System.nanoTime() - start;
        Arrays.sort(nanos);
        return new Result(requests, concurrency, total, nanos, errors.get());
    }

    /** times one call, in milliseconds */
    public static double time(Runnable r) {
        long t = System.nanoTime();
        r.run();
        return (System.nanoTime() - t) / 1_000_000.0;
    }

    /** median of n timed calls (smooths out a single slow call) */
    public static double median(int n, Runnable r) {
        double[] t = new double[n];
        for (int i = 0; i < n; i++) t[i] = time(r);
        Arrays.sort(t);
        return t[n / 2];
    }

    public static String ms(double millis) {
        if (millis >= 60_000) return String.format(Locale.ROOT, "%.1f min", millis / 60_000);
        if (millis >= 1000) return String.format(Locale.ROOT, "%.2f s", millis / 1000);
        if (millis >= 10) return String.format(Locale.ROOT, "%.0f ms", millis);
        return String.format(Locale.ROOT, "%.1f ms", millis);
    }

    public static String num(long n) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN")).format(n);
    }

    /** short unique id, so every run uses its own keys and rows */
    public static String runId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    public static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }
}
