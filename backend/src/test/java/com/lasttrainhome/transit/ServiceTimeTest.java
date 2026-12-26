package com.lasttrainhome.transit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ServiceTimeTest {

    @ParameterizedTest
    @CsvSource({"00:00:00, 0", "18:05:09, 65109", "24:00:00, 86400", "25:10:00, 90600"})
    void convertsBothWaysIncludingAfterMidnight(String text, int seconds) {
        assertEquals(seconds, ServiceTime.parse(text));
        assertEquals(text, ServiceTime.format(seconds));
    }

    @Test
    void acceptsAnHourWithoutItsLeadingZero() {
        assertEquals(ServiceTime.parse("06:30:00"), ServiceTime.parse("6:30:00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "18:05", "18:60:00", "18:00:60", "-1:00:00", "six"})
    void rejectsAnythingElse(String text) {
        assertThrows(IllegalArgumentException.class, () -> ServiceTime.parse(text));
    }
}
