package dev.Tributino.FinSight.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

public final class ConcurrencySupport {

    private ConcurrencySupport() {
    }

    public record Outcome<T>(T value, Throwable error) {
        public boolean isSuccess() {
            return error == null;
        }
    }

    public static <T> List<Outcome<T>> runConcurrently(int threads, Callable<T> task) throws Exception {
        return runConcurrently(Collections.nCopies(threads, task));
    }

    public static <T> List<Outcome<T>> runConcurrently(List<Callable<T>> tasks) throws Exception {
        int threads = tasks.size();

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Outcome<T>>> futures = new ArrayList<>();

        try {
            for (Callable<T> task : tasks) {
                futures.add(executor.submit((Callable<Outcome<T>>) () -> {
                    readyLatch.countDown();
                    startLatch.await();
                    try {
                        return new Outcome<>(task.call(), null);
                    } catch (Throwable error) {
                        return new Outcome<>(null, error);
                    }
                }));
            }

            assertThat(readyLatch.await(10, TimeUnit.SECONDS))
                    .as("All threads should be ready")
                    .isTrue();

            startLatch.countDown();

            List<Outcome<T>> results = new ArrayList<>();
            for (Future<Outcome<T>> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;

        } finally {
            executor.shutdownNow();
        }
    }

    public static boolean eventually(Duration timeout, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(50);
        }
        return condition.getAsBoolean();
    }
}
