package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class CalendarReaderTest {

    private static final String EXCEPTIONS = "service_id,date,exception_type\n";

    private TestFeed feed;

    @BeforeEach
    void startWithAValidFeed(@TempDir Path folder) {
        feed = new TestFeed(folder);
    }

    @ParameterizedTest
    @CsvSource({
        "2027-01-15, true",   // Friday
        "2027-01-16, false",  // Saturday
        "2027-01-17, false",  // Sunday
        "2027-01-18, true"})  // Monday
    void aWeekdayServiceRestsAtTheWeekend(LocalDate date, boolean runs) throws IOException {
        feed.replace("calendar.txt", "DAILY,1,1,1,1,1,1,1", "DAILY,1,1,1,1,1,0,0");

        assertEquals(runs, onlyService().runsOn(date));
        assertTrue(onlyService().covers(date));
    }

    @Test
    void theStartAndEndDatesAreBothIncluded() throws IOException {
        Service service = onlyService();

        assertFalse(service.covers(LocalDate.of(2026, 12, 31)));
        assertTrue(service.runsOn(LocalDate.of(2027, 1, 1)));
        assertTrue(service.runsOn(LocalDate.of(2027, 12, 31)));
        assertFalse(service.covers(LocalDate.of(2028, 1, 1)));
    }

    @Test
    void exceptionsAddAndRemoveSingleDates() throws IOException {
        feed.replace("calendar.txt", "DAILY,1,1,1,1,1,1,1", "DAILY,1,1,1,1,1,0,0");
        feed.put("calendar_dates.txt", EXCEPTIONS + "DAILY,20270116,1\nDAILY,20270118,2\nDAILY,20280205,1\n");
        Service service = onlyService();

        assertTrue(service.runsOn(LocalDate.of(2027, 1, 16)), "added Saturday");
        assertFalse(service.runsOn(LocalDate.of(2027, 1, 18)), "removed Monday");
        assertTrue(service.covers(LocalDate.of(2027, 1, 18)), "a removed date is still covered");
        assertTrue(service.runsOn(LocalDate.of(2028, 2, 5)), "added after the end date");
        assertFalse(service.covers(LocalDate.of(2028, 2, 4)), "the day before it is not covered");
    }

    @Test
    void aFeedMayUseCalendarDatesAlone() throws IOException {
        feed.remove("calendar.txt");
        feed.put("calendar_dates.txt", EXCEPTIONS + "DAILY,20270115,1\nDAILY,20270117,1\nDAILY,20270116,2\n");
        Service service = onlyService();

        assertTrue(service.runsOn(LocalDate.of(2027, 1, 15)));
        assertFalse(service.runsOn(LocalDate.of(2027, 1, 16)));
        assertTrue(service.covers(LocalDate.of(2027, 1, 16)));
        assertTrue(service.runsOn(LocalDate.of(2027, 1, 17)));
        assertFalse(service.covers(LocalDate.of(2027, 1, 18)));
    }

    @Test
    void aServiceMayExistOnlyInCalendarDatesBesideCalendar() throws IOException {
        feed.put("calendar_dates.txt", EXCEPTIONS + "FESTIVAL,20270126,1\n");
        feed.append("trips.txt", "R,FESTIVAL,T2");
        feed.append("stop_times.txt", "T2,10:00:00,10:00:00,X,1\nT2,10:20:00,10:20:00,Y,2");

        assertEquals(List.of("DAILY", "FESTIVAL"), feed.read().services().stream().map(Service::id).toList());
    }

    @Test
    void acceptsARealLeapDay() throws IOException {
        feed.replace("calendar.txt", "20271231", "20280229");
        assertTrue(onlyService().runsOn(LocalDate.of(2028, 2, 29)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"20270229", "20271301", "2027-1-5", "2027011", "20270115+0530", "today", ""})
    void rejectsDatesThatAreNotReal(String date) {
        feed.replace("calendar.txt", "20271231", date);
        feed.assertInvalid(date.isEmpty() ? "calendar.txt, row 2, end_date: must not be blank" : "calendar.txt, row 2, end_date: must be a real date");
        feed.replace("calendar.txt", "," + "20270101," + date, ",20270101,20271231");
        feed.put("calendar_dates.txt", EXCEPTIONS + "DAILY," + date + ",1\n");
        feed.assertInvalid(date.isEmpty() ? "calendar_dates.txt, row 2, date: must not be blank" : "calendar_dates.txt, row 2, date: must be a real date");
    }

    @Test
    void rejectsAServiceThatEndsBeforeItStarts() {
        feed.replace("calendar.txt", "20271231", "20261231");
        feed.assertInvalid("calendar.txt, row 2, end_date: is before start_date for service DAILY");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "", "yes"})
    void rejectsAnUnclearWeekday(String value) {
        feed.replace("calendar.txt", "DAILY,1,1,1,1,1,1,1", "DAILY,1,1,1,1,1,1," + value);
        feed.assertInvalid("calendar.txt, row 2, sunday: must");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "3", ""})
    void rejectsAnUnknownExceptionType(String type) {
        feed.put("calendar_dates.txt", EXCEPTIONS + "DAILY,20270115," + type + "\n");
        feed.assertInvalid("calendar_dates.txt, row 2, exception_type: must");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "2"})
    void rejectsTwoExceptionsForOneDate(String secondType) {
        feed.put("calendar_dates.txt", EXCEPTIONS + "DAILY,20270115,1\nDAILY,20270115," + secondType + "\n");
        feed.assertInvalid("calendar_dates.txt, row 3, date: service DAILY already has an exception on 2027-01-15");
    }

    @Test
    void rejectsAServiceKnownOnlyFromRemovedDates() {
        feed.put("calendar_dates.txt", EXCEPTIONS + "DIALY,20270115,2\n");
        feed.assertInvalid("calendar_dates.txt, service DIALY: has only removed dates");
    }

    @Test
    void rejectsRepeatedAndBlankServices() {
        feed.put("calendar_dates.txt", EXCEPTIONS + ",20270115,1\n");
        feed.assertInvalid("calendar_dates.txt, row 2, service_id: must not be blank");
        feed.append("calendar.txt", "DAILY,1,1,1,1,1,1,1,20280101,20281231");
        feed.assertInvalid("calendar.txt, row 3, service_id: DAILY is repeated");
    }

    @Test
    void rejectsAFeedWithNoCalendar() {
        feed.remove("calendar.txt");
        feed.assertInvalid("calendar.txt and calendar_dates.txt are both missing");
    }

    private Service onlyService() throws IOException {
        List<Service> services = feed.read().services();
        assertEquals(1, services.size());
        return services.getFirst();
    }
}
