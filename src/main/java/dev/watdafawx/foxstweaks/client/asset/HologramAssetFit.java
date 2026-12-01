package dev.watdafawx.foxstweaks.client.asset;

import dev.watdafawx.foxstweaks.hologram.asset.AssetFrames;
import dev.watdafawx.foxstweaks.hologram.asset.AssetLimits;
import org.w3c.dom.Node;

import javax.annotation.Nullable;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Makes a picture fit the server's upload rules before it is sent, the in-game counterpart of the web page's
 * {@code fit.ts}: a still that is too big or too wide is scaled down and re-encoded, an animated GIF that is too long,
 * too fast or too heavy is thinned out into a frame bundle. Anything that already fits is returned untouched, so a
 * normal PNG keeps its exact bytes.
 *
 * <p>Pure Java (ImageIO, the same reader the server validates with), no Minecraft classes, so it runs on a worker thread.
 */
public final class HologramAssetFit {
    /** What the server's decoder refuses outright (see {@link AssetFrames#sanitize}). */
    private static final int BOMB_SIDE = 4096;
    private static final long BOMB_PIXELS = 4_194_304L;
    /** Largest source we will even try to open. */
    private static final long OPEN_PIXELS = 100_000_000L;
    /** The server re-encodes every frame, so aim below its byte cap. */
    private static final double STILL_TARGET = 0.85;
    private static final double BUNDLE_TARGET = 0.70;

    public record Result(byte[] bytes, String note) {
    }

    /** A client-decoded multi-frame animation (GIF or APNG), ready for trim preview and range fitting. */
    public record DecodedAnimation(List<BufferedImage> frames, List<Integer> delaysMs, int width, int height,
                                   int totalMs, boolean apng) {
        /** Index of the frame showing at {@code timeMs} (clamped to {@code [0, totalMs - 1]}). */
        public int frameAt(int timeMs) {
            if (this.frames.isEmpty())
                return 0;
            int t = Math.max(0, Math.min(timeMs, Math.max(0, this.totalMs - 1)));
            int pos = 0;
            for (int i = 0; i < this.delaysMs.size(); i++) {
                pos += Math.max(10, this.delaysMs.get(i));
                if (t < pos)
                    return i;
            }
            return this.frames.size() - 1;
        }

        /** How many frames overlap {@code [startMs, startMs + lengthMs)} after fps thinning against {@code limits}. */
        public int plannedFrames(int startMs, int lengthMs, AssetLimits limits) {
            int maxCapMs = Math.max(1, limits.seconds()) * 1000;
            int wantedMs = lengthMs <= 0 ? maxCapMs : Math.min(lengthMs, maxCapMs);
            int start = Math.max(0, Math.min(startMs, Math.max(0, this.totalMs - 1)));
            int end = Math.min(this.totalMs, start + Math.max(100, wantedMs));
            int minDelay = (int) Math.ceil(1000.0 / Math.max(1, limits.fps()));
            int kept = 0;
            int lastDelay = 0;
            int pos = 0;
            for (int i = 0; i < this.delaysMs.size(); i++) {
                int d = Math.max(10, this.delaysMs.get(i));
                int s = Math.max(pos, start);
                int e = Math.min(pos + d, end);
                pos += d;
                if (e <= s)
                    continue;
                int overlap = e - s;
                if (kept > 0 && lastDelay < minDelay) {
                    lastDelay += overlap;
                } else {
                    kept++;
                    lastDelay = overlap;
                }
            }
            return Math.min(AssetLimits.MAX_FRAMES, Math.max(1, kept));
        }
    }

    private HologramAssetFit() {
    }

    /**
     * Decodes a multi-frame animation (GIF or APNG) on the client; returns {@code null} for still images or
     * unreadable formats.
     */
    @Nullable
    public static DecodedAnimation decodeAnimation(byte[] bytes) throws IOException {
        if (isPng(bytes) && hasPngChunk(bytes, "acTL")) {
            DecodedAnimation apng = readApng(bytes);
            if (apng != null)
                return apng;
        }
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext())
                return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, false);
                if (!"gif".equalsIgnoreCase(reader.getFormatName()))
                    return null;
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > OPEN_PIXELS)
                    throw new IOException("Picture is too large to open (" + width + "x" + height + ")");
                List<BufferedImage> frames = new ArrayList<>();
                List<Integer> delaysMs = new ArrayList<>();
                readGif(reader, frames, delaysMs);
                if (frames.size() <= 1)
                    return null;
                int total = 0;
                for (int d : delaysMs)
                    total += Math.max(10, d);
                int sw = frames.getFirst().getWidth();
                int sh = frames.getFirst().getHeight();
                return new DecodedAnimation(frames, delaysMs, sw, sh, total, false);
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * @param bytes a PNG, JPEG, BMP, GIF or APNG (anything ImageIO opens)
     * @return the bytes to upload and a short note on what changed (empty when nothing did)
     * @throws IOException when the picture cannot be read or cannot be made to fit
     */
    public static Result fit(byte[] bytes, AssetLimits limits) throws IOException {
        if (isPng(bytes) && hasPngChunk(bytes, "acTL")) {
            DecodedAnimation apng = readApng(bytes);
            if (apng != null)
                return fitAnimationRange(apng, 0, apng.totalMs(), limits);
        }
        List<BufferedImage> frames = new ArrayList<>();
        List<Integer> delaysMs = new ArrayList<>();
        int width;
        int height;
        boolean gif;
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext())
                throw new IOException("Cannot read this picture. Use PNG, JPEG or GIF (convert WebP first)");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, false);
                width = reader.getWidth(0);
                height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > OPEN_PIXELS)
                    throw new IOException("Picture is too large to open (" + width + "x" + height + ")");
                gif = "gif".equalsIgnoreCase(reader.getFormatName());
                if (gif) {
                    readGif(reader, frames, delaysMs);
                } else {
                    frames.add(toArgb(reader.read(0)));
                }
            } finally {
                reader.dispose();
            }
        }
        if (frames.isEmpty())
            throw new IOException("The picture has no frames");

        if (frames.size() == 1)
            return fitStill(bytes, frames.getFirst(), width, height, limits);
        return fitAnimation(bytes, frames, delaysMs, frames.getFirst().getWidth(), frames.getFirst().getHeight(), limits);
    }

    // ---------------------------------------------------------------- stills

    private static Result fitStill(byte[] original, BufferedImage image, int width, int height, AssetLimits limits)
            throws IOException {
        int maxSide = Math.max(16, Math.min(limits.dimension(), BOMB_SIDE));
        boolean fine = original.length <= limits.fileBytes() && width <= BOMB_SIDE && height <= BOMB_SIDE
                && (long) width * height <= BOMB_PIXELS;
        if (fine)
            return new Result(original, "");

        int[] size = within(width, height, maxSide, BOMB_PIXELS);
        boolean alpha = hasAlpha(image);
        long target = (long) (limits.fileBytes() * STILL_TARGET);
        double factor = 1.0;
        for (int round = 0; round < 8; round++) {
            int w = Math.max(1, (int) Math.round(size[0] * factor));
            int h = Math.max(1, (int) Math.round(size[1] * factor));
            BufferedImage scaled = scale(image, w, h);
            byte[] out = png(scaled);
            if (out.length > target && !alpha)
                out = jpeg(scaled, out.length > target * 3 ? 0.7F : 0.85F);
            if (out.length <= target)
                return new Result(out, "resized " + width + "x" + height + " to " + w + "x" + h);
            factor *= 0.75;
        }
        throw new IOException("Could not shrink this picture under the " + limits.fileBytes() / 1024 + " KB limit");
    }

    // ---------------------------------------------------------------- animations

    private static Result fitAnimation(byte[] original, List<BufferedImage> frames, List<Integer> delaysMs, int width,
                                       int height, AssetLimits limits) throws IOException {
        int minDelay = (int) Math.ceil(1000.0 / Math.max(1, limits.fps()));
        long total = 0;
        for (int d : delaysMs)
            total += Math.max(d, minDelay);
        boolean fine = original.length <= limits.fileBytes() && width <= Math.min(limits.dimension(), BOMB_SIDE)
                && height <= Math.min(limits.dimension(), BOMB_SIDE) && (long) width * height <= BOMB_PIXELS
                && frames.size() <= AssetLimits.MAX_FRAMES && (long) width * height * frames.size() <= AssetLimits.PIXEL_BUDGET
                && total <= limits.seconds() * 1000L
                && delaysMs.stream().allMatch(d -> d >= minDelay);
        if (fine)
            return new Result(original, "");

        int realTotal = 0;
        for (int d : delaysMs)
            realTotal += Math.max(10, d);
        return fitAnimationRange(new DecodedAnimation(frames, delaysMs, width, height, realTotal, false), 0, realTotal, limits);
    }

    /**
     * Builds an FTAS bundle from only the frames overlapping {@code [startMs, startMs + lengthMs)}, thinning fast
     * frames and shrinking dimensions so the bundle fits {@code limits}.
     */
    public static Result fitAnimationRange(DecodedAnimation anim, int startMs, int lengthMs, AssetLimits limits)
            throws IOException {
        int minDelay = (int) Math.ceil(1000.0 / Math.max(1, limits.fps()));
        int maxCapMs = Math.max(1, limits.seconds()) * 1000;
        int start = Math.max(0, Math.min(startMs, Math.max(0, anim.totalMs() - 1)));
        int wantedMs = lengthMs <= 0 ? maxCapMs : Math.min(lengthMs, maxCapMs);
        int end = Math.min(anim.totalMs(), start + Math.max(100, wantedMs));

        // Keep the source's own timing within [start, end); merge sub-minDelay frames into the preceding kept frame
        // so the first kept frame is always the real frame at startMs.
        List<BufferedImage> rawKept = new ArrayList<>();
        List<Integer> rawDelay = new ArrayList<>();
        int pos = 0;
        for (int i = 0; i < anim.frames().size(); i++) {
            int d = Math.max(anim.delaysMs().get(i), 10);
            int s = Math.max(pos, start);
            int e = Math.min(pos + d, end);
            pos += d;
            if (e <= s)
                continue;
            int overlap = e - s;
            if (!rawKept.isEmpty() && rawDelay.getLast() < minDelay) {
                rawDelay.set(rawDelay.size() - 1, rawDelay.getLast() + overlap);
            } else {
                rawKept.add(anim.frames().get(i));
                rawDelay.add(overlap);
            }
        }
        if (rawKept.isEmpty()) {
            int idx = anim.frameAt(start);
            rawKept.add(anim.frames().get(idx));
            rawDelay.add(Math.max(minDelay, Math.min(wantedMs, 1000)));
        }

        // Enforce server's exact duration & frame-count ceilings: AssetFrames sums max(delay, minDelay) <= seconds*1000.
        List<BufferedImage> kept = new ArrayList<>();
        List<Integer> keptDelay = new ArrayList<>();
        int elapsed = 0;
        for (int i = 0; i < rawKept.size() && kept.size() < AssetLimits.MAX_FRAMES; i++) {
            int d = Math.max(minDelay, Math.min(30000, rawDelay.get(i)));
            if (elapsed + d > maxCapMs && !kept.isEmpty())
                break;
            if (d > maxCapMs)
                d = maxCapMs;
            kept.add(rawKept.get(i));
            keptDelay.add(d);
            elapsed += d;
        }
        if (kept.isEmpty())
            throw new IOException("Could not fit this animation inside " + limits.seconds() + " seconds");

        boolean alpha = kept.stream().anyMatch(HologramAssetFit::hasAlpha);
        int maxSide = Math.max(16, Math.min(limits.dimension(), BOMB_SIDE));
        long framePixelCap = Math.min(BOMB_PIXELS, AssetLimits.PIXEL_BUDGET / Math.max(1, kept.size()));
        int[] size = within(anim.width(), anim.height(), maxSide, framePixelCap);
        long target = (long) (limits.fileBytes() * BUNDLE_TARGET);
        double factor = 1.0;
        for (int round = 0; round < 8; round++) {
            int w = Math.max(1, (int) Math.round(size[0] * factor));
            int h = Math.max(1, (int) Math.round(size[1] * factor));
            List<byte[]> encoded = new ArrayList<>();
            long sum = 0;
            for (BufferedImage f : kept) {
                BufferedImage s = scale(f, w, h);
                byte[] b = alpha ? png(s) : jpeg(s, 0.8F);
                encoded.add(b);
                sum += b.length;
                if (sum > target)
                    break;
            }
            if (sum <= target) {
                byte[] bundle = new AssetFrames(encoded, keptDelay, w, h).encode();
                if (bundle.length <= target)
                    return new Result(bundle, "fitted " + kept.size() + " frames " + w + "x" + h);
            }
            factor *= 0.8;
        }
        throw new IOException("Could not shrink this animation under the " + limits.fileBytes() / 1024 + " KB limit");
    }

    // ---------------------------------------------------------------- APNG

    private static boolean isPng(byte[] b) {
        return b.length >= 24 && b[0] == (byte) 137 && b[1] == 80 && b[2] == 78 && b[3] == 71
                && b[4] == 13 && b[5] == 10 && b[6] == 26 && b[7] == 10;
    }

    private static boolean hasPngChunk(byte[] b, String name) {
        int pos = 8;
        while (pos + 12 <= b.length) {
            int len = ByteBuffer.wrap(b, pos, 4).getInt();
            if (len < 0 || pos + 12L + len > b.length)
                return false;
            if (b[pos + 4] == name.charAt(0) && b[pos + 5] == name.charAt(1)
                    && b[pos + 6] == name.charAt(2) && b[pos + 7] == name.charAt(3))
                return true;
            pos += 12 + len;
        }
        return false;
    }

    /**
     * Decodes an APNG by re-wrapping each frame's {@code IDAT}/{@code fdAT} chunks into a standalone PNG for ImageIO
     * and compositing frames onto the logical canvas. Returns {@code null} if malformed or single-frame.
     */
    @Nullable
    private static DecodedAnimation readApng(byte[] b) {
        try {
            byte[] ihdr = null;
            List<byte[]> shared = new ArrayList<>();
            record Fctl(int w, int h, int x, int y, int delayMs, int dispose, int blend) {}
            List<Fctl> fctls = new ArrayList<>();
            List<List<byte[]>> frameData = new ArrayList<>();
            boolean seenFctl = false;
            int numFrames = 0;

            int pos = 8;
            while (pos + 12 <= b.length) {
                int len = ByteBuffer.wrap(b, pos, 4).getInt();
                if (len < 0 || pos + 12L + len > b.length)
                    return null;
                String type = new String(b, pos + 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
                int dataOff = pos + 8;
                if ("IHDR".equals(type) && len == 13) {
                    ihdr = new byte[13];
                    System.arraycopy(b, dataOff, ihdr, 0, 13);
                } else if ("PLTE".equals(type) || "tRNS".equals(type) || "gAMA".equals(type)
                        || "cHRM".equals(type) || "sRGB".equals(type)) {
                    byte[] raw = new byte[12 + len];
                    System.arraycopy(b, pos, raw, 0, raw.length);
                    shared.add(raw);
                } else if ("acTL".equals(type) && len >= 8) {
                    numFrames = ByteBuffer.wrap(b, dataOff, 4).getInt();
                    if (numFrames <= 1 || numFrames > 4000)
                        return null;
                } else if ("fcTL".equals(type) && len == 26) {
                    ByteBuffer buf = ByteBuffer.wrap(b, dataOff, 26);
                    buf.getInt(); // seq
                    int fw = buf.getInt(), fh = buf.getInt(), fx = buf.getInt(), fy = buf.getInt();
                    int dNum = buf.getShort() & 0xFFFF;
                    int dDen = buf.getShort() & 0xFFFF;
                    int dispose = buf.get() & 0xFF;
                    int blend = buf.get() & 0xFF;
                    int delayMs = Math.max(10, Math.round(dNum * 1000.0F / (dDen == 0 ? 100 : dDen)));
                    fctls.add(new Fctl(fw, fh, fx, fy, delayMs, dispose, blend));
                    frameData.add(new ArrayList<>());
                    seenFctl = true;
                } else if ("IDAT".equals(type) && seenFctl && !frameData.isEmpty()) {
                    byte[] d = new byte[len];
                    System.arraycopy(b, dataOff, d, 0, len);
                    frameData.getLast().add(d);
                } else if ("fdAT".equals(type) && len > 4 && !frameData.isEmpty()) {
                    byte[] d = new byte[len - 4];
                    System.arraycopy(b, dataOff + 4, d, 0, len - 4);
                    frameData.getLast().add(d);
                } else if ("IEND".equals(type)) {
                    break;
                }
                pos += 12 + len;
            }
            if (ihdr == null || fctls.size() <= 1)
                return null;
            int sw = ByteBuffer.wrap(ihdr, 0, 4).getInt();
            int sh = ByteBuffer.wrap(ihdr, 4, 4).getInt();
            if (sw < 1 || sh < 1 || (long) sw * sh > OPEN_PIXELS)
                return null;

            BufferedImage canvas = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
            List<BufferedImage> out = new ArrayList<>(fctls.size());
            List<Integer> delays = new ArrayList<>(fctls.size());
            int total = 0;
            for (int i = 0; i < fctls.size(); i++) {
                Fctl f = fctls.get(i);
                List<byte[]> chunks = frameData.get(i);
                if (chunks.isEmpty() || f.w < 1 || f.h < 1 || f.x < 0 || f.y < 0 || f.x + f.w > sw || f.y + f.h > sh)
                    continue;
                byte[] framePng = buildSinglePng(ihdr, f.w, f.h, shared, chunks);
                BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(framePng));
                if (decoded == null)
                    return null;
                BufferedImage previous = null;
                if (f.dispose == 2) {
                    previous = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D pg = previous.createGraphics();
                    pg.drawImage(canvas, 0, 0, null);
                    pg.dispose();
                }
                Graphics2D g = canvas.createGraphics();
                g.setComposite(f.blend == 0 ? AlphaComposite.Src : AlphaComposite.SrcOver);
                g.drawImage(decoded, f.x, f.y, null);
                g.dispose();

                BufferedImage copy = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
                Graphics2D cg = copy.createGraphics();
                cg.setComposite(AlphaComposite.Src);
                cg.drawImage(canvas, 0, 0, null);
                cg.dispose();
                out.add(copy);
                delays.add(f.delayMs);
                total += f.delayMs;

                if (f.dispose == 1) {
                    Graphics2D clr = canvas.createGraphics();
                    clr.setComposite(AlphaComposite.Clear);
                    clr.fillRect(f.x, f.y, f.w, f.h);
                    clr.dispose();
                } else if (f.dispose == 2 && previous != null) {
                    canvas = previous;
                }
            }
            if (out.size() <= 1)
                return null;
            return new DecodedAnimation(out, delays, sw, sh, total, true);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static byte[] buildSinglePng(byte[] baseIhdr, int w, int h, List<byte[]> shared, List<byte[]> idats)
            throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(baos);
        out.write(new byte[] { (byte) 137, 80, 78, 71, 13, 10, 26, 10 });
        byte[] ihdr = baseIhdr.clone();
        ByteBuffer.wrap(ihdr).putInt(0, w).putInt(4, h);
        writePngChunk(out, "IHDR", ihdr);
        for (byte[] raw : shared)
            out.write(raw);
        for (byte[] data : idats)
            writePngChunk(out, "IDAT", data);
        writePngChunk(out, "IEND", new byte[0]);
        return baos.toByteArray();
    }

    private static void writePngChunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] tb = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.writeInt(data.length);
        out.write(tb);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(tb);
        crc.update(data);
        out.writeInt((int) crc.getValue());
    }

    /** All frames drawn onto the logical screen, honouring offsets, disposal and transparency. */
    private static void readGif(ImageReader reader, List<BufferedImage> out, List<Integer> delaysMs) throws IOException {
        int count = reader.getNumImages(true);
        int sw = 0;
        int sh = 0;
        IIOMetadata stream = reader.getStreamMetadata();
        if (stream != null) {
            Node root = stream.getAsTree("javax_imageio_gif_stream_1.0");
            Node lsd = child(root, "LogicalScreenDescriptor");
            if (lsd != null) {
                sw = attr(lsd, "logicalScreenWidth", 0);
                sh = attr(lsd, "logicalScreenHeight", 0);
            }
        }
        if (sw < 1 || sh < 1) {
            sw = reader.getWidth(0);
            sh = reader.getHeight(0);
        }
        if (count > 4000)
            throw new IOException("This GIF has too many frames to open");

        BufferedImage canvas = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
        BufferedImage previous = null;
        int lastDisposal = 0;
        int lastX = 0;
        int lastY = 0;
        int lastW = 0;
        int lastH = 0;
        for (int i = 0; i < count; i++) {
            BufferedImage frame = reader.read(i);
            Node meta = reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
            Node desc = child(meta, "ImageDescriptor");
            Node gce = child(meta, "GraphicControlExtension");
            int x = desc == null ? 0 : attr(desc, "imageLeftPosition", 0);
            int y = desc == null ? 0 : attr(desc, "imageTopPosition", 0);
            int delay = gce == null ? 10 : attr(gce, "delayTime", 10);
            String disposal = gce == null ? "none" : ((IIOMetadataNode) gce).getAttribute("disposalMethod");

            // Undo the previous frame's disposal before drawing this one.
            if (lastDisposal == 2) {
                Graphics2D g = canvas.createGraphics();
                g.setComposite(AlphaComposite.Clear);
                g.fillRect(lastX, lastY, lastW, lastH);
                g.dispose();
            } else if (lastDisposal == 3 && previous != null) {
                Graphics2D g = canvas.createGraphics();
                g.setComposite(AlphaComposite.Src);
                g.drawImage(previous, 0, 0, null);
                g.dispose();
            }
            int d = disposal.equals("restoreToBackgroundColor") ? 2 : disposal.equals("restoreToPrevious") ? 3 : 0;
            if (d == 3) {
                previous = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = previous.createGraphics();
                g.drawImage(canvas, 0, 0, null);
                g.dispose();
            }
            Graphics2D g = canvas.createGraphics();
            g.drawImage(frame, x, y, null);
            g.dispose();

            BufferedImage copy = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D cg = copy.createGraphics();
            cg.setComposite(AlphaComposite.Src);
            cg.drawImage(canvas, 0, 0, null);
            cg.dispose();
            out.add(copy);
            delaysMs.add(Math.max(1, delay) * 10);

            lastDisposal = d;
            lastX = x;
            lastY = y;
            lastW = frame.getWidth();
            lastH = frame.getHeight();
        }
    }

    // ---------------------------------------------------------------- pixels

    private static Node child(Node parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeName().equals(name))
                return n;
        }
        return null;
    }

    private static int attr(Node node, String name, int fallback) {
        try {
            return Integer.parseInt(((IIOMetadataNode) node).getAttribute(name));
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** Largest size with the same shape under both the side and the pixel cap (never larger than the source). */
    static int[] within(int w, int h, int maxSide, long maxPixels) {
        double s = Math.min(1.0, Math.min(maxSide / (double) Math.max(w, h), Math.sqrt(maxPixels / ((double) w * h))));
        return new int[]{Math.max(1, (int) Math.floor(w * s)), Math.max(1, (int) Math.floor(h * s))};
    }

    private static BufferedImage toArgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_ARGB)
            return src;
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    private static boolean hasAlpha(BufferedImage image) {
        if (!image.getColorModel().hasAlpha())
            return false;
        int step = Math.max(1, image.getWidth() * image.getHeight() / 40000);
        int w = image.getWidth();
        for (int i = 0; i < w * image.getHeight(); i += step) {
            if ((image.getRGB(i % w, i / w) >>> 24) < 255)
                return true;
        }
        return false;
    }

    /** Scales in halving steps, which keeps a big reduction from turning into nearest-neighbour noise. */
    private static BufferedImage scale(BufferedImage src, int w, int h) {
        BufferedImage cur = src;
        int cw = src.getWidth();
        int ch = src.getHeight();
        if (cw == w && ch == h)
            return src;
        while (cw > w * 2 || ch > h * 2) {
            cw = Math.max(w, cw / 2);
            ch = Math.max(h, ch / 2);
            cur = draw(cur, cw, ch);
        }
        return draw(cur, w, h);
    }

    private static BufferedImage draw(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "PNG", out))
            throw new IOException("No PNG writer");
        return out.toByteArray();
    }

    private static byte[] jpeg(BufferedImage image, float quality) throws IOException {
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(java.awt.Color.BLACK);
        g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
        g.drawImage(image, 0, 0, null);
        g.dispose();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             var stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(rgb, null, null), param);
            stream.flush();
            return out.toByteArray();
        } finally {
            writer.dispose();
        }
    }
}
