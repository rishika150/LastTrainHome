package com.lasttrainhome.benchmark;

import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import java.io.IOException;
import java.nio.file.Path;

/** Writes a dense network to a file, for the load test. */
public final class NetworkFile {

    private NetworkFile() {
    }

    public static void main(String[] arguments) throws IOException {
        new SyntheticNetwork(Integer.parseInt(arguments[1]), Shape.DENSE, 1).write(Path.of(arguments[0]));
    }
}
