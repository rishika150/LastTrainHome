package com.lasttrainhome.transit;

import com.lasttrainhome.transit.ImportException.Reason;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Reads services from calendar.txt, calendar_dates.txt, or both. */
final class CalendarReader {

    private static final String[] WEEKLY_COLUMNS = {"service_id", "monday", "tuesday", "wednesday", "thursday",
        "friday", "saturday", "sunday", "start_date", "end_date"};

    List<Service> read(GtfsArchive archive) {
        boolean hasWeekly = archive.contains("calendar.txt");
        boolean hasExceptions = archive.contains("calendar_dates.txt");
        if (!hasWeekly && !hasExceptions) {
            throw new ImportException(Reason.INVALID_DATA, "calendar.txt and calendar_dates.txt are both missing, and one is needed");
        }
        Map<String, Service> services = new TreeMap<>();
        if (hasWeekly) {
            readWeekly(archive, services);
        }
        if (hasExceptions) {
            addExceptions(archive, services);
        }
        return List.copyOf(services.values());
    }

    private void readWeekly(GtfsArchive archive, Map<String, Service> services) {
        for (GtfsRow row : archive.rows("calendar.txt", WEEKLY_COLUMNS)) {
            String id = row.required("service_id");
            LocalDate start = row.date("start_date");
            LocalDate end = row.date("end_date");
            if (end.isBefore(start)) {
                throw row.invalid("end_date", "is before start_date for service " + id);
            }
            Service service = new Service(id, weekdays(row), start, end, Set.of(), Set.of());
            if (services.put(id, service) != null) {
                throw row.invalid("service_id", id + " is repeated");
            }
        }
    }

    private void addExceptions(GtfsArchive archive, Map<String, Service> services) {
        Map<String, Set<LocalDate>> added = new TreeMap<>();
        Map<String, Set<LocalDate>> removed = new TreeMap<>();
        for (GtfsRow row : archive.rows("calendar_dates.txt", "service_id", "date", "exception_type")) {
            String id = row.required("service_id");
            LocalDate date = row.date("date");
            Set<LocalDate> addedDates = added.computeIfAbsent(id, key -> new HashSet<>());
            Set<LocalDate> removedDates = removed.computeIfAbsent(id, key -> new HashSet<>());
            if (addedDates.contains(date) || removedDates.contains(date)) {
                throw row.invalid("date", "service " + id + " already has an exception on " + date);
            }
            String type = row.required("exception_type");
            switch (type) {
                case "1" -> addedDates.add(date);
                case "2" -> removedDates.add(date);
                default -> throw row.invalid("exception_type", "must be 1 or 2 but was '" + type + "'");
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
            throw new ImportException(Reason.INVALID_DATA,
                    "calendar_dates.txt, service " + id + ": has only removed dates, so it never runs");
        }
        return new Service(id, Set.of(), Collections.min(added), Collections.max(added), added, removed);
    }

    private Set<DayOfWeek> weekdays(GtfsRow row) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            String column = day.name().toLowerCase(Locale.ROOT);
            String value = row.required(column);
            switch (value) {
                case "1" -> days.add(day);
                case "0" -> { }
                default -> throw row.invalid(column, "must be 0 or 1 but was '" + value + "'");
            }
        }
        return days;
    }
}
