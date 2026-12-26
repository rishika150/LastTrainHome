package com.lasttrainhome.transit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/** Reads rows from one file in a GTFS ZIP. */
final class GtfsTable {

    private static final CSVFormat CSV =
            CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true).get();

    private GtfsTable() {
    }

    static List<CSVRecord> rows(ZipFile zip, String fileName) throws IOException {
        ZipEntry entry = zip.getEntry(fileName);
        if (entry == null) {
            throw new IllegalArgumentException("Missing " + fileName);
        }
        try (InputStream content = zip.getInputStream(entry)) {
            String text = new String(content.readAllBytes(), StandardCharsets.UTF_8);
            // Some tools put a byte order mark first, which would otherwise join the first column name.
            String csv = text.startsWith("\uFEFF") ? text.substring(1) : text;
            try (CSVParser parser = CSVParser.parse(csv, CSV)) {
                return parser.getRecords();
            }
        }
    }

    static String requiredId(CSVRecord row, String column) {
        String id = row.get(column);
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Blank " + column + " in row " + row.getRecordNumber());
        }
        return id;
    }
}
