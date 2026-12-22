package edu.course.lab08;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BatchProcessorTest {
    private final BatchProcessor<Integer, Integer> processor = new BatchProcessor<>();

    @Test
    void returnsEmptyResultsForEmptyInput() throws InterruptedException {
        TaskFunction<Integer, Integer> function = input -> {
            throw new AssertionError("An empty batch cannot run a task");
        };

        try (var executor = Executors.newFixedThreadPool(2)) {
            assertTrue(processor.processSequentially(List.of(), function).isEmpty());
            assertTrue(processor.processConcurrently(List.of(), function, executor).isEmpty());
        }
    }

    @Test
    void returnsSuccessfulResultsAndPreservesInput() throws InterruptedException {
        List<Integer> inputs = new ArrayList<>(List.of(3, 1, 3));
        List<Integer> original = List.copyOf(inputs);
        TaskFunction<Integer, Integer> square = input -> input * input;

        assertSuccessfulResults(List.of(9, 1, 9), processor.processSequentially(inputs, square));
        assertEquals(original, inputs);

        try (var executor = Executors.newFixedThreadPool(2)) {
            assertSuccessfulResults(List.of(9, 1, 9), processor.processConcurrently(inputs, square, executor));
        }
        assertEquals(original, inputs);
    }

    @Test
    void keepsSuccessfulResultsOnBothSidesOfAFailure() throws InterruptedException {
        IOException error = new IOException("Invalid input");
        TaskFunction<Integer, Integer> function = input -> {
            if (input < 0) {
                throw error;
            }
            return input * 10;
        };
        List<Integer> inputs = List.of(1, -1, 2);

        assertPartialFailure(error, processor.processSequentially(inputs, function));
        try (var executor = Executors.newFixedThreadPool(2)) {
            assertPartialFailure(error, processor.processConcurrently(inputs, function, executor));
        }
    }

    @Test
    void returnsInputOrderWhenSecondTaskFinishesFirst() throws InterruptedException {
        CountDownLatch completedTask = new CountDownLatch(1);
        try (var executor = new ThreadPoolExecutor(2, 2, 0, SECONDS, new LinkedBlockingQueue<>()) {
            @Override
            protected void afterExecute(Runnable task, Throwable failure) {
                super.afterExecute(task, failure);
                completedTask.countDown();
            }
        }) {
            List<TaskResult<Integer>> results = processor.processConcurrently(List.of(1, 2), input -> {
                if (input == 1) {
                    assertTrue(completedTask.await(5, SECONDS));
                }
                return input * 10;
            }, executor);

            assertSuccessfulResults(List.of(10, 20), results);
        }
    }

    @Test
    void poolStaysUsableUntilOwnerShutsItDown() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            processor.processConcurrently(List.of(1, 2), input -> input, executor);

            assertFalse(executor.isShutdown());
            assertEquals(42, executor.submit(() -> 42).get(5, SECONDS));
        } finally {
            executor.shutdown();
        }
        assertTrue(executor.awaitTermination(5, SECONDS));
    }

    @Test
    void callerInterruptionCancelsRunningTask() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch workerInterrupted = new CountDownLatch(1);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var batch = new FutureTask<>(() -> processor.processConcurrently(List.of(1), input -> {
                running.countDown();
                try {
                    release.await();
                    return input;
                } catch (InterruptedException exception) {
                    workerInterrupted.countDown();
                    throw exception;
                }
            }, executor));
            Thread caller = Thread.ofPlatform().start(batch);

            try {
                assertTrue(running.await(5, SECONDS));
                caller.interrupt();

                var failure = assertThrows(ExecutionException.class, () -> batch.get(5, SECONDS));
                assertInstanceOf(InterruptedException.class, failure.getCause());
                assertTrue(workerInterrupted.await(5, SECONDS));
                assertFalse(executor.isShutdown());
            } finally {
                release.countDown();
                caller.interrupt();
                caller.join();
            }
        }
    }

    @Test
    void sequentialInterruptionRestoresTheFlagAndStopsTheBatch() {
        var interruption = new InterruptedException("Stop the batch");
        try {
            var failure = assertThrows(IllegalStateException.class,
                    () -> processor.processSequentially(List.of(1, 2), input -> {
                        assertEquals(1, input);
                        throw interruption;
                    }));

            assertSame(interruption, failure.getCause());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    private void assertSuccessfulResults(List<Integer> expected, List<TaskResult<Integer>> results) {
        assertEquals(expected.size(), results.size());
        for (int index = 0; index < results.size(); index++) {
            assertSuccess(index, expected.get(index), results.get(index));
        }
    }

    private void assertPartialFailure(IOException error, List<TaskResult<Integer>> results) {
        assertEquals(3, results.size());
        assertSuccess(0, 10, results.get(0));

        TaskResult<Integer> failure = results.get(1);
        assertEquals(1, failure.index());
        assertFalse(failure.isSuccess());
        assertNull(failure.value());
        assertSame(error, failure.error());

        assertSuccess(2, 20, results.get(2));
    }

    private void assertSuccess(int index, int value, TaskResult<Integer> result) {
        assertEquals(index, result.index());
        assertTrue(result.isSuccess());
        assertEquals(value, result.value());
        assertNull(result.error());
    }
}
