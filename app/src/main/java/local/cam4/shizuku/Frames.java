package local.cam4.shizuku;

import java.nio.ByteBuffer;

/** Converts raw sensor / YUV buffers into small ARGB pixel arrays. Pure Java so it can be unit tested. */
final class Frames {
    final int[] px; final int w, h;
    private Frames(int[] px, int w, int h) { this.px = px; this.w = w; this.h = h; }

    /** Even step, so a Bayer/spectral mosaic is always sampled at the same spot in the pattern. */
    static int step(int w, int h, int max) {
        int s = (Math.max(w, h) + max - 1) / max;
        if (s <= 1) return 1;
        return (s & 1) == 1 ? s + 1 : s;
    }

    private static int clamp(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    static Frames yuv(ByteBuffer y, int yRow, int yPix, ByteBuffer u, ByteBuffer v, int cRow, int cPix,
                      int width, int height, int max) {
        int s = step(width, height, max), w = width / s, h = height / s;
        int[] out = new int[w * h];
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
            int sx = i * s, sy = j * s;
            int Y = y.get(sy * yRow + sx * yPix) & 255;
            int c = (sy / 2) * cRow + (sx / 2) * cPix;
            int U = (u.get(c) & 255) - 128, V = (v.get(c) & 255) - 128;
            int r = clamp(Y + (359 * V >> 8)), g = clamp(Y - ((88 * U + 183 * V) >> 8)), b = clamp(Y + (454 * U >> 8));
            out[j * w + i] = 0xFF000000 | r << 16 | g << 8 | b;
        }
        return new Frames(out, w, h);
    }

    static final int GRAY8 = 8, RAW10 = 10, RAW12 = 12, RAW16 = 16;

    /** Single-channel data, stretched to full contrast. The buffer must be little endian for RAW16. */
    static Frames gray(ByteBuffer d, int row, int bits, int width, int height, int max) {
        int s = step(width, height, max), w = width / s, h = height / s;
        int[] v = new int[w * h];
        int lo = Integer.MAX_VALUE, hi = 0;
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
            int x = i * s, o = j * s * row, p;
            switch (bits) {
                case RAW16: p = d.getShort(o + x * 2) & 0xFFFF; break;
                case RAW10: p = (d.get(o + x / 4 * 5 + x % 4) & 255) << 2
                              | (d.get(o + x / 4 * 5 + 4) >> (x % 4 * 2)) & 3; break;
                case RAW12: p = (d.get(o + x / 2 * 3 + x % 2) & 255) << 4
                              | (d.get(o + x / 2 * 3 + 2) >> (x % 2 * 4)) & 15; break;
                default: p = d.get(o + x) & 255;
            }
            v[j * w + i] = p; lo = Math.min(lo, p); hi = Math.max(hi, p);
        }
        int range = Math.max(1, hi - lo);
        for (int k = 0; k < v.length; k++) {
            int g = (int) ((v[k] - lo) * 255L / range);
            v[k] = 0xFF000000 | g << 16 | g << 8 | g;
        }
        return new Frames(v, w, h);
    }
}
