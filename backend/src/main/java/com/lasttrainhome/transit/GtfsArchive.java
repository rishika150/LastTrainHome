package com.lasttrainhome.transit;

import com.lasttrainhome.transit.ImportException.Reason;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;

/**
 * Reads the files of a GTFS ZIP, within limits on size.
 *
 * <p>Everything is read from a private copy made at the start, so changing or replacing the original
 * during an import has no effect. The checksum describes exactly the bytes that were imported.
 */
final class GtfsArchive implements AutoCloseable {

    private static final CSVFormat CSV = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
            .setTrim(true).setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).get();

    private final Path original;
    final Path copy;
    private final ZipFile zip;
    private final String checksum;
    private final long maxUnpackedBytes;
    private long unpackedBytes;

    GtfsArchive(Path original, ImportLimits limits) {
        this.original = original;
        maxUnpackedBytes = limits.maxUnpackedBytes();
        byte[] content = content(limits.maxArchiveBytes());
        checksum = sha256(content);
        try {
            copy = Files.createTempFile("timetable-", ".zip");
        } catch (IOException problem) {
            throw unreadable(problem);
        }
        try {
            Files.write(copy, content);
            zip = new ZipFile(copy.toFile());
        } catch (IOException problem) {
            deleteCopy();
            throw unreadable(problem);
        }
    }

    /** The SHA-256 of the archive. */
    String checksum() {
        return checksum;
    }

    boolean contains(String fileName) {
        return zip.getEntry(fileName) != null;
    }

    List<GtfsRow> rows(String fileName, String... requiredColumns) {
        try (CSVParser parser = CSVParser.parse(text(fileName), CSV)) {
            for (String column : requiredColumns) {
                if (!parser.getHeaderNames().contains(column)) {
                    throw invalid(fileName, "is missing the column " + column);
                }
            }
            List<GtfsRow> rows = new ArrayList<>();
            for (CSVRecord record : parser) {
                GtfsRow row = new GtfsRow(fileName, record);
                if (record.size() > parser.getHeaderNames().size()) {
                    throw row.invalid("whole row", "has more values than there are columns");
                }
                rows.add(row);
            }
            return rows;
        } catch (IOException | UncheckedIOException | IllegalArgumentException problem) {
            throw new ImportException(Reason.INVALID_DATA,
                    fileName + " is not a valid CSV file: " + problem.getMessage(), problem);
        }
    }

    @Override
    public void close() {
        try {
            zip.close();
        } catch (IOException problem) {
            throw unreadable(problem);
        } finally {
            deleteCopy();
        }
    }

    private byte[] content(long maxBytes) {
        try (InputStream input = Files.newInputStream(original)) {
            byte[] content = readAtMost(input, maxBytes);
            if (content.length > maxBytes) {
                throw new ImportException(Reason.UNREADABLE,
                        original.getFileName() + " is larger than the limit of " + maxBytes + " bytes");
            }
            return content;
        } catch (IOException problem) {
            throw unreadable(problem);
        }
    }

    /** Reads one byte past the limit when there is more, so that the caller can tell. */
    private static byte[] readAtMost(InputStream input, long limit) throws IOException {
        return input.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, limit + 1));
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java platform provides SHA-256", impossible);
        }
    }

    private void deleteCopy() {
        try {
            Files.deleteIfExists(copy);
        } catch (IOException problem) {
            throw unreadable(problem);
        }
    }

    private String text(String fileName) {
        ZipEntry entry = zip.getEntry(fileName);
        if (entry == null) {
            boolean inFolder = zip.stream().anyMatch(each -> each.getName().endsWith("/" + fileName));
            throw invalid(fileName, inFolder ? "must not be inside a folder of the archive" : "is missing");
        }
        if (zip.stream().filter(each -> each.getName().equals(fileName)).count() > 1) {
            throw invalid(fileName, "appears more than once in the archive");
        }
        try (InputStream content = zip.getInputStream(entry)) {
            // Counts what is really unpacked, because the size stated in an archive can be wrong.
            byte[] bytes = readAtMost(content, maxUnpackedBytes - unpackedBytes);
            unpackedBytes += bytes.length;
            if (unpackedBytes > maxUnpackedBytes) {
                throw new ImportException(Reason.UNREADABLE,
                        fileName + " passes the limit of " + maxUnpackedBytes + " bytes of unpacked text");
            }
            requireUndamaged(entry, bytes);
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            // Some tools put a byte order mark first, which would otherwise join the first column name.
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException problem) {
            throw new ImportException(Reason.INVALID_DATA, fileName + " is not valid UTF-8 text", problem);
        } catch (IOException problem) {
            throw unreadable(problem);
        }
    }

    /** Java does not compare the unpacked data with the checksum stored for it, so a changed time could go unnoticed. */
    private static void requireUndamaged(ZipEntry entry, byte[] bytes) {
        CRC32 checksum = new CRC32();
        checksum.update(bytes);
        if (checksum.getValue() != entry.getCrc()) {
            throw new ImportException(Reason.UNREADABLE, entry.getName() + " is damaged: its checksum does not match");
        }
    }

    private ImportException unreadable(IOException problem) {
        return new ImportException(Reason.UNREADABLE, "Cannot read " + original.getFileName() + ": " + problem, problem);
    }

    private static ImportException invalid(String fileName, String problem) {
        return new ImportException(Reason.INVALID_DATA, fileName + " " + problem);
    }
}
