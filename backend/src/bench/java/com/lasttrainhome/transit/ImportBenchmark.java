package com.lasttrainhome.transit;

import com.lasttrainhome.benchmark.SyntheticNetwork;
import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/** Reading and checking a whole archive, which happens once for each timetable and not for requests. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 4, time = 2)
@Measurement(iterations = 5, time = 2)
@State(Scope.Benchmark)
public class ImportBenchmark {

    @Param({"50", "150", "300", "500"})
    int stations;

    private Path file;

    @Setup
    public void writeArchive() throws IOException {
        file = Files.createTempFile("network", ".zip");
        new SyntheticNetwork(stations, Shape.DENSE, 1).write(file);
    }

    @TearDown
    public void deleteArchive() throws IOException {
        Files.delete(file);
    }

    @Benchmark
    public TimetableSnapshot readAndValidate() {
        return SyntheticNetwork.read(file);
    }
}
