package edu.course.lab08;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

public final class BatchProcessor<T, R> {

    public List<TaskResult<R>> processSequentially(
            List<T> inputs,
            TaskFunction<T, R> function) {
        List<TaskResult<R>> results = new ArrayList<>(inputs.size());
        for (T input : inputs) {
            int index = results.size();
            try {
                results.add(TaskResult.success(index, function.apply(input)));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Sequential batch was interrupted", exception);
            } catch (Exception exception) {
                results.add(TaskResult.failure(index, exception));
            }
        }
        return results;
    }

    public List<TaskResult<R>> processConcurrently(
            List<T> inputs,
            TaskFunction<T, R> function,
            ExecutorService executor) throws InterruptedException {
        List<Callable<R>> tasks = new ArrayList<>(inputs.size());
        for (T input : inputs) {
            tasks.add(() -> function.apply(input));
        }

        List<Future<R>> futures = executor.invokeAll(tasks);
        List<TaskResult<R>> results = new ArrayList<>(futures.size());
        for (Future<R> future : futures) {
            int index = results.size();
            try {
                results.add(TaskResult.success(index, future.get()));
            } catch (ExecutionException exception) {
                Throwable cause = exception.getCause();
                if (cause instanceof Error error) {
                    throw error;
                }
                results.add(TaskResult.failure(index, cause instanceof Exception failure ? failure : exception));
            } catch (CancellationException exception) {
                results.add(TaskResult.failure(index, exception));
            }
        }
        return results;
    }
}
