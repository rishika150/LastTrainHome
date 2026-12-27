package com.lasttrainhome.transit;

/** The largest archive to accept, and the most text to unpack from it. */
public record ImportLimits(long maxArchiveBytes, long maxUnpackedBytes) {

    private static final long MEGABYTE = 1024 * 1024;

    /** Generous for one metro network: a public copy of the Delhi feed is about 1 MB. */
    public static final ImportLimits DEFAULT = new ImportLimits(10 * MEGABYTE, 50 * MEGABYTE);

    public ImportLimits {
        if (maxArchiveBytes <= 0 || maxUnpackedBytes <= 0) {
            throw new IllegalArgumentException("Import limits must be positive");
        }
    }
}
