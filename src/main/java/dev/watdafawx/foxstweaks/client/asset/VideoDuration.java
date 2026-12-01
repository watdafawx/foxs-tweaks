package dev.watdafawx.foxstweaks.client.asset;

/**
 * Lightweight pure-Java container header parser that reads a video's duration in milliseconds without invoking ffmpeg:
 * MP4/MOV ({@code moov/mvhd}), WebM/MKV (EBML {@code Segment/Info/Duration}) and AVI ({@code hdrl/avih}).
 *
 * <p>Returns {@code 0} when the format is unrecognised or the header is missing/truncated; callers treat 0 as
 * "unknown duration" rather than refusing the file.
 */
public final class VideoDuration {
    private VideoDuration() {
    }

    /** Duration in milliseconds, or 0 when unknown. */
    public static int probeMs(byte[] data) {
        if (data == null || data.length < 16)
            return 0;
        try {
            if (data[4] == 'f' && data[5] == 't' && data[6] == 'y' && data[7] == 'p')
                return probeMp4(data);
            if ((data[0] & 0xFF) == 0x1A && (data[1] & 0xFF) == 0x45
                    && (data[2] & 0xFF) == 0xDF && (data[3] & 0xFF) == 0xA3)
                return probeEbml(data);
            if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                    && data[8] == 'A' && data[9] == 'V' && data[10] == 'I')
                return probeAvi(data);
        } catch (RuntimeException ignored) {
        }
        return 0;
    }

    // ---------------------------------------------------------------- MP4 / MOV

    private static int probeMp4(byte[] b) {
        int pos = 0;
        int len = b.length;
        while (pos + 8 <= len) {
            long size = u32(b, pos);
            int type = s32(b, pos + 4);
            int hdr = 8;
            if (size == 1 && pos + 16 <= len) {
                size = u64(b, pos + 8);
                hdr = 16;
            } else if (size == 0) {
                size = len - pos;
            }
            if (size < hdr || pos + size > len)
                break;
            if (type == 0x6D6F6F76) { // 'moov'
                return scanMoov(b, pos + hdr, (int) (pos + size));
            }
            pos += (int) size;
        }
        return 0;
    }

    private static int scanMoov(byte[] b, int start, int end) {
        int pos = start;
        while (pos + 8 <= end) {
            long size = u32(b, pos);
            int type = s32(b, pos + 4);
            int hdr = 8;
            if (size == 1 && pos + 16 <= end) {
                size = u64(b, pos + 8);
                hdr = 16;
            } else if (size == 0) {
                size = end - pos;
            }
            if (size < hdr || pos + size > end)
                break;
            if (type == 0x6D766864) { // 'mvhd'
                int d = pos + hdr;
                int boxEnd = (int) (pos + size);
                if (d + 20 > boxEnd)
                    return 0;
                int version = b[d] & 0xFF;
                if (version == 0 && d + 20 <= boxEnd) {
                    long timescale = u32(b, d + 12);
                    long duration = u32(b, d + 16);
                    if (timescale > 0 && duration > 0)
                        return clampMs((duration * 1000.0) / timescale);
                } else if (version == 1 && d + 32 <= boxEnd) {
                    long timescale = u32(b, d + 20);
                    long duration = u64(b, d + 24);
                    if (timescale > 0 && duration > 0)
                        return clampMs((duration * 1000.0) / timescale);
                }
                return 0;
            }
            pos += (int) size;
        }
        return 0;
    }

    // ---------------------------------------------------------------- WebM / MKV (EBML)

    private static int probeEbml(byte[] b) {
        int[] p = { 0 };
        int limit = b.length;
        // Skip EBML header, locate Segment (0x18538067)
        while (p[0] < limit) {
            long id = readEbmlId(b, p, limit);
            long size = readEbmlSize(b, p, limit);
            if (id < 0)
                return 0;
            int contentEnd = size < 0 ? limit : (int) Math.min(limit, p[0] + size);
            if (id == 0x18538067L) { // Segment
                return scanEbmlSegment(b, p[0], contentEnd);
            }
            if (size < 0)
                return 0;
            p[0] = contentEnd;
        }
        return 0;
    }

    private static int scanEbmlSegment(byte[] b, int start, int end) {
        int[] p = { start };
        // Only scan the first few top-level children; Info is near the start (cap iterations for safety).
        for (int iter = 0; iter < 64 && p[0] < end; iter++) {
            long id = readEbmlId(b, p, end);
            long size = readEbmlSize(b, p, end);
            if (id < 0)
                return 0;
            int contentEnd = size < 0 ? end : (int) Math.min(end, p[0] + size);
            if (id == 0x1549A966L) { // Info
                return scanEbmlInfo(b, p[0], contentEnd);
            }
            if (size < 0)
                return 0;
            p[0] = contentEnd;
        }
        return 0;
    }

    private static int scanEbmlInfo(byte[] b, int start, int end) {
        int[] p = { start };
        long scaleNs = 1_000_000L; // EBML default: 1 ms per tick
        double duration = 0.0;
        while (p[0] < end) {
            long id = readEbmlId(b, p, end);
            long size = readEbmlSize(b, p, end);
            if (id < 0 || size < 0 || p[0] + size > end)
                break;
            int at = p[0];
            int len = (int) size;
            if (id == 0x2AD7B1L && len >= 1 && len <= 8) { // TimestampScale
                long v = 0;
                for (int i = 0; i < len; i++)
                    v = (v << 8) | (b[at + i] & 0xFF);
                if (v > 0)
                    scaleNs = v;
            } else if (id == 0x4489L) { // Duration (IEEE float 4 or 8 bytes)
                if (len == 4)
                    duration = Float.intBitsToFloat(s32(b, at));
                else if (len == 8)
                    duration = Double.longBitsToDouble(u64(b, at));
            }
            p[0] = at + len;
        }
        if (duration > 0.0 && Double.isFinite(duration))
            return clampMs((duration * scaleNs) / 1_000_000.0);
        return 0;
    }

    private static long readEbmlId(byte[] b, int[] p, int end) {
        if (p[0] >= end)
            return -1;
        int first = b[p[0]] & 0xFF;
        if (first == 0)
            return -1;
        int len = Integer.numberOfLeadingZeros(first) - 24 + 1;
        if (len < 1 || len > 4 || p[0] + len > end)
            return -1;
        long v = first;
        for (int i = 1; i < len; i++)
            v = (v << 8) | (b[p[0] + i] & 0xFF);
        p[0] += len;
        return v;
    }

    private static long readEbmlSize(byte[] b, int[] p, int end) {
        if (p[0] >= end)
            return -1;
        int first = b[p[0]] & 0xFF;
        if (first == 0)
            return -1;
        int len = Integer.numberOfLeadingZeros(first) - 24 + 1;
        if (len < 1 || len > 8 || p[0] + len > end)
            return -1;
        long mask = (1L << (8 - len)) - 1;
        long v = first & mask;
        long allOnes = mask;
        for (int i = 1; i < len; i++) {
            v = (v << 8) | (b[p[0] + i] & 0xFF);
            allOnes = (allOnes << 8) | 0xFF;
        }
        p[0] += len;
        return v == allOnes ? -1 : v;
    }

    // ---------------------------------------------------------------- AVI

    private static int probeAvi(byte[] b) {
        // Scan first 4 KB for 'avih' chunk: microSecPerFrame (LE u32 at +8), totalFrames (LE u32 at +24).
        int limit = Math.min(b.length - 32, 4096);
        for (int i = 12; i < limit; i++) {
            if (b[i] == 'a' && b[i + 1] == 'v' && b[i + 2] == 'i' && b[i + 3] == 'h') {
                long usecPerFrame = u32le(b, i + 8);
                long totalFrames = u32le(b, i + 24);
                if (usecPerFrame > 0 && totalFrames > 0)
                    return clampMs((usecPerFrame * (double) totalFrames) / 1000.0);
                return 0;
            }
        }
        return 0;
    }

    private static int clampMs(double ms) {
        if (!Double.isFinite(ms) || ms <= 0)
            return 0;
        return (int) Math.min(Integer.MAX_VALUE, Math.round(ms));
    }

    private static int s32(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    private static long u32(byte[] b, int o) {
        return s32(b, o) & 0xFFFFFFFFL;
    }

    private static long u32le(byte[] b, int o) {
        return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8) | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
    }

    private static long u64(byte[] b, int o) {
        return (((long) s32(b, o)) << 32) | u32(b, o + 4);
    }
}
