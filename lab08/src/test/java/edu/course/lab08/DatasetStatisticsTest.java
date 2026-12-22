package edu.course.lab08;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DatasetStatisticsTest {

    @Test
    void processesIndependentDatasetPartsIncludingAnInvalidOne() throws InterruptedException {
        int[] firstPart = {2, -1, 4};
        int[] lastPart = {3, 4};
        var processor = new BatchProcessor<int[], DatasetStatistics>();

        try (var executor = Executors.newFixedThreadPool(2)) {
            List<TaskResult<DatasetStatistics>> results = processor.processConcurrently(
                    List.of(firstPart, new int[0], lastPart), DatasetStatistics::calculate, executor);

            assertEquals(3, results.size());
            assertEquals(new DatasetStatistics(5, 5.0 / 3), results.get(0).value());
            assertFalse(results.get(1).isSuccess());
            assertInstanceOf(IllegalArgumentException.class, results.get(1).error());
            assertEquals(new DatasetStatistics(7, 3.5), results.get(2).value());
        }

        assertArrayEquals(new int[]{2, -1, 4}, firstPart);
        assertArrayEquals(new int[]{3, 4}, lastPart);
    }

    @Test
    void keepsSumsLargerThanAnInt() {
        var values = new int[]{Integer.MAX_VALUE, Integer.MAX_VALUE};

        assertEquals(new DatasetStatistics(4_294_967_294L, Integer.MAX_VALUE),
                DatasetStatistics.calculate(values));
    }

    @Test
    void rejectsMissingDatasetPart() {
        assertThrows(IllegalArgumentException.class, () -> DatasetStatistics.calculate(null));
    }
}
