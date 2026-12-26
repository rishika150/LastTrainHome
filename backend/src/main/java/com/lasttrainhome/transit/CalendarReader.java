package com.lasttrainhome.transit;

import static com.lasttrainhome.transit.GtfsTable.requiredId;
import static com.lasttrainhome.transit.GtfsTable.rows;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVRecord;

/** Reads services from calendar.txt, calendar_dates.txt, or both. */
final class CalendarReader {

    List<Service> read(ZipFile zip) throws IOException {
        boolean hasWeekly = zip.getEntry("calendar.txt") != null;
        boolean hasExceptions = zip.getEntry("calendar_dates.txt") != null;
        if (!hasWeekly && !hasExceptions) {
            throw new IllegalArgumentException("A feed needs calendar.txt or calendar_dates.txt");
        }
        Map<String, Service> services = new TreeMap<>();
        if (hasWeekly) {
            readWeekly(zip, services);
        }
        if (hasExceptions) {
            addExceptions(zip, services);
        }
        return List.copyOf(services.values());
    }

    private void readWeekly(ZipFile zip, Map<String, Service> services) throws IOException {
        for (CSVRecord row : rows(zip, "calendar.txt")) {
            String id = requiredId(row, "service_id");
            LocalDate start = date(row, "start_date");
            LocalDate end = date(row, "end_date");
            if (end.isBefore(start)) {
                throw new IllegalArgumentException("Service " + id + " ends before it starts");
            }
            Service service = new Service(id, weekdays(row), start, end, Set.of(), Set.of());
            if (services.put(id, service) != null) {
                throw new IllegalArgumentException("Repeated service_id " + id);
            }
        }
    }

    private void addExceptions(ZipFile zip, Map<String, Service> services) throws IOException {
        Map<String, Set<LocalDate>> added = new TreeMap<>();
        Map<String, Set<LocalDate>> removed = new TreeMap<>();
        for (CSVRecord row : rows(zip, "calendar_dates.txt")) {
            String id = requiredId(row, "service_id");
            LocalDate date = date(row, "date");
            Set<LocalDate> addedDates = added.computeIfAbsent(id, key -> new HashSet<>());
            Set<LocalDate> removedDates = removed.computeIfAbsent(id, key -> new HashSet<>());
            if (addedDates.contains(date) || removedDates.contains(date)) {
                throw new IllegalArgumentException("Service " + id + " has two exceptions on " + date);
            }
            String type = row.get("exception_type");
            switch (type) {
                case "1" -> addedDates.add(date);
                case "2" -> removedDates.add(date);
                default -> throw new IllegalArgumentException("exception_type must be 1 or 2 but was '" + type + "'");
            }
        }
        for (String id : added.keySet()) {
            services.put(id, withExceptions(id, services.get(id), added.get(id), removed.get(id)));
        }
    }

    /** A service that is not in calendar.txt runs only on its added dates. */
    private Service withExceptions(String id, Service weekly, Set<LocalDate> added, Set<LocalDate> removed) {
        if (weekly != null) {
            return new Service(id, weekly.weekdays(), weekly.start(), weekly.end(), added, removed);
        }
        if (added.isEmpty()) {
            throw new IllegalArgumentException("Service " + id + " only has removed dates, so it never runs");
        }
        return new Service(id, Set.of(), Collections.min(added), Collections.max(added), added, removed);
    }

    private Set<DayOfWeek> weekdays(CSVRecord row) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            String column = day.name().toLowerCase(Locale.ROOT);
            String value = row.get(column);
            switch (value) {
                case "1" -> days.add(day);
                case "0" -> { }
                default -> throw new IllegalArgumentException(column + " must be 0 or 1 but was '" + value + "'");
            }
        }
        return days;
    }

    private LocalDate date(CSVRecord row, String column) {
        String text = row.get(column);
        try {
            // The length check matters because this format also allows a trailing zone offset.
            if (text.length() == 8) {
                return LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE);
            }
        } catch (DateTimeException invalid) {
            // Reported below together with dates of the wrong length.
        }
        throw new IllegalArgumentException(column + " must be a real date such as 20270115 but was '" + text + "'");
    }
}
