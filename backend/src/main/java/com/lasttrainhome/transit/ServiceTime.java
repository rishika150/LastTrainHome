package com.lasttrainhome.transit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts between GTFS times and seconds from the start of the service day.
 * Hours may pass 24: a train at 01:10 after a late evening is written 25:10:00.
 */
public final class ServiceTime {

    private static final Pattern FORMAT = Pattern.compile("(\\d{1,2}):([0-5]\\d):([0-5]\\d)");

    private ServiceTime() {
    }

    public static int parse(String text) {
        Matcher matcher = FORMAT.matcher(text);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Expected a time such as 18:05:00 but found '" + text + "'");
        }
        return Integer.parseInt(matcher.group(1)) * 3600
                + Integer.parseInt(matcher.group(2)) * 60
                + Integer.parseInt(matcher.group(3));
    }

    public static String format(int seconds) {
        return "%02d:%02d:%02d".formatted(seconds / 3600, seconds / 60 % 60, seconds % 60);
    }
}
