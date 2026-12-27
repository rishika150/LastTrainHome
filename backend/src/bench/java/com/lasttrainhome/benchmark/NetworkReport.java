package com.lasttrainhome.benchmark;

import com.lasttrainhome.benchmark.SyntheticNetwork.Shape;
import com.lasttrainhome.transit.Timetable;
import com.lasttrainhome.transit.TimetableSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Prints the size of each network. */
public final class NetworkReport {

    private NetworkReport() {
    }

    public static void main(String[] arguments) throws IOException {
        System.out.println("stations,shape,lines,interchanges,trips,stop_times,hops_on_travel_date,archive_kb,version");
        for (Shape shape : Shape.values()) {
            for (int stations : new int[] {50, 150, 300, 500}) {
                Path file = Files.createTempFile("network", ".zip");
                new SyntheticNetwork(stations, shape, 1).write(file);
                TimetableSnapshot snapshot = SyntheticNetwork.read(file);
                Timetable timetable = snapshot.timetable();
                List<String> lines = timetable.trips().stream().map(trip -> trip.route().id()).distinct().toList();
                long interchanges = timetable.stations().stream().filter(station -> station.platforms().size() > 2).count();
                System.out.println(String.join(",", "" + stations, "" + shape, "" + lines.size(), "" + interchanges,
                        "" + timetable.trips().size(),
                        "" + timetable.trips().stream().mapToInt(trip -> trip.stopTimes().size()).sum(),
                        "" + timetable.runsFor(SyntheticNetwork.DATE).stream().mapToInt(run -> run.stopTimes().size() - 1).sum(),
                        "" + Files.size(file) / 1024, snapshot.dataset().version()));
                Files.delete(file);
            }
        }
    }
}
