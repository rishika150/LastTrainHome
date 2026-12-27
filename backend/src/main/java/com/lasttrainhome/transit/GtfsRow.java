package com.lasttrainhome.transit;

import com.lasttrainhome.transit.ImportException.Reason;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.apache.commons.csv.CSVRecord;

/** One row of a GTFS file, which can say exactly where a problem is. */
record GtfsRow(String fileName, CSVRecord record) {

    String required(String column) {
        String value = optional(column);
        if (value.isEmpty()) {
            throw invalid(column, "must not be blank");
        }
        return value;
    }

    /** A blank value and a column that is absent both mean that nothing was given. */
    String optional(String column) {
        return record.isSet(column) ? record.get(column) : "";
    }

    LocalDate date(String column) {
        String text = required(column);
        try {
            // The length check matters because this format also allows a trailing zone offset.
            if (text.length() == 8) {
                return LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE);
            }
        } catch (DateTimeException invalid) {
            // Reported below together with dates of the wrong length.
        }
        throw invalid(column, "must be a real date such as 20270115 but was '" + text + "'");
    }

    ImportException invalid(String column, String problem) {
        return new ImportException(Reason.INVALID_DATA, place(column) + problem);
    }

    ImportException unsupported(String column, String problem) {
        return new ImportException(Reason.UNSUPPORTED, place(column) + problem);
    }

    private String place(String column) {
        // The header is row 1, as it would be in a spreadsheet.
        return fileName + ", row " + (record.getRecordNumber() + 1) + ", " + column + ": ";
    }
}
