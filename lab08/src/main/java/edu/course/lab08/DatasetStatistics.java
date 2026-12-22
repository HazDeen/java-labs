package edu.course.lab08;

public record DatasetStatistics(long sum, double average) {

    public static DatasetStatistics calculate(int[] values) {
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("Dataset part must contain at least one value");
        }

        long sum = 0;
        for (int value : values) {
            sum += value;
        }
        return new DatasetStatistics(sum, (double) sum / values.length);
    }
}
