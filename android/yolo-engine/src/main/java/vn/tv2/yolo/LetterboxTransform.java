package vn.tv2.yolo;

import java.util.Arrays;

/**
 * Ultralytics-compatible letterbox resize & inverse coordinate transform (pure Java).
 * Preserves aspect ratio, pads with constant 114/255 gray, and maps predicted boxes
 * back to original image pixel coordinates clipped to [0, origWidth] x [0, origHeight].
 */
public final class LetterboxTransform {
    public static final float PAD_NORM = 114f / 255f;

    public final int origWidth;
    public final int origHeight;
    public final int targetSize;
    public final float scale;
    public final int resizedWidth;
    public final int resizedHeight;
    public final int padLeft;
    public final int padTop;

    private LetterboxTransform(
            int origWidth,
            int origHeight,
            int targetSize,
            float scale,
            int resizedWidth,
            int resizedHeight,
            int padLeft,
            int padTop) {
        this.origWidth = origWidth;
        this.origHeight = origHeight;
        this.targetSize = targetSize;
        this.scale = scale;
        this.resizedWidth = resizedWidth;
        this.resizedHeight = resizedHeight;
        this.padLeft = padLeft;
        this.padTop = padTop;
    }

    public static LetterboxTransform compute(int origWidth, int origHeight, int targetSize) {
        if (origWidth <= 0 || origHeight <= 0 || targetSize <= 0) {
            throw new IllegalArgumentException(
                    "Dimensions must be positive: " + origWidth + "x" + origHeight + " -> " + targetSize);
        }
        float scale = Math.min((float) targetSize / origWidth, (float) targetSize / origHeight);
        int resizedW = Math.max(1, Math.min(targetSize, Math.round(origWidth * scale)));
        int resizedH = Math.max(1, Math.min(targetSize, Math.round(origHeight * scale)));
        float padX = (targetSize - resizedW) / 2.0f;
        float padY = (targetSize - resizedH) / 2.0f;
        int left = Math.max(0, Math.round(padX - 0.1f));
        int top = Math.max(0, Math.round(padY - 0.1f));
        if (left + resizedW > targetSize) left = targetSize - resizedW;
        if (top + resizedH > targetSize) top = targetSize - resizedH;
        return new LetterboxTransform(origWidth, origHeight, targetSize, scale, resizedW, resizedH, left, top);
    }

    /**
     * Maps center-size box (cx, cy, w, h) from model input space back to original image pixels.
     * Returns null if the clipped box has zero or negative area.
     */
    public BoxF toOriginalBox(float cx, float cy, float bw, float bh, boolean normalizedCoords) {
        float mul = normalizedCoords ? (float) targetSize : 1f;
        float mcx = cx * mul;
        float mcy = cy * mul;
        float mbw = bw * mul;
        float mbh = bh * mul;

        float x1 = (mcx - mbw * 0.5f - padLeft) / scale;
        float y1 = (mcy - mbh * 0.5f - padTop) / scale;
        float x2 = (mcx + mbw * 0.5f - padLeft) / scale;
        float y2 = (mcy + mbh * 0.5f - padTop) / scale;

        float left = clamp(x1, 0f, origWidth);
        float top = clamp(y1, 0f, origHeight);
        float right = clamp(x2, 0f, origWidth);
        float bottom = clamp(y2, 0f, origHeight);

        if (!(right > left && bottom > top)) {
            return null;
        }
        return new BoxF(left, top, right, bottom);
    }

    /**
     * Bilinearly resizes ARGB pixels into letterboxed NHWC float RGB [0, 1] buffer
     * matching OpenCV cv2.resize(INTER_LINEAR) + constant pad 114/255.
     */
    public void letterboxArgbToFloatRgb(int[] argbPixels, float[] outRgb) {
        if (argbPixels == null || argbPixels.length != origWidth * origHeight) {
            throw new IllegalArgumentException("Input pixel buffer length mismatch");
        }
        int expected = targetSize * targetSize * 3;
        if (outRgb == null || outRgb.length != expected) {
            throw new IllegalArgumentException("Output RGB buffer length mismatch");
        }
        Arrays.fill(outRgb, PAD_NORM);

        float ratioX = (float) origWidth / resizedWidth;
        float ratioY = (float) origHeight / resizedHeight;

        for (int dy = 0; dy < resizedHeight; dy++) {
            float sy = (dy + 0.5f) * ratioY - 0.5f;
            int y0 = (int) Math.floor(sy);
            float wy = sy - y0;
            if (y0 < 0) {
                y0 = 0;
                wy = 0f;
            }
            int y1 = Math.min(y0 + 1, origHeight - 1);
            if (y0 >= origHeight - 1) {
                y0 = origHeight - 1;
                y1 = y0;
                wy = 0f;
            }
            float wy0 = 1f - wy;
            int dstRow = (padTop + dy) * targetSize;
            int srcRow0 = y0 * origWidth;
            int srcRow1 = y1 * origWidth;

            for (int dx = 0; dx < resizedWidth; dx++) {
                float sx = (dx + 0.5f) * ratioX - 0.5f;
                int x0 = (int) Math.floor(sx);
                float wx = sx - x0;
                if (x0 < 0) {
                    x0 = 0;
                    wx = 0f;
                }
                int x1 = Math.min(x0 + 1, origWidth - 1);
                if (x0 >= origWidth - 1) {
                    x0 = origWidth - 1;
                    x1 = x0;
                    wx = 0f;
                }
                float wx0 = 1f - wx;

                int p00 = argbPixels[srcRow0 + x0];
                int p10 = argbPixels[srcRow0 + x1];
                int p01 = argbPixels[srcRow1 + x0];
                int p11 = argbPixels[srcRow1 + x1];

                float w00 = wx0 * wy0;
                float w10 = wx * wy0;
                float w01 = wx0 * wy;
                float w11 = wx * wy;

                float r = ((p00 >>> 16) & 255) * w00 + ((p10 >>> 16) & 255) * w10
                        + ((p01 >>> 16) & 255) * w01 + ((p11 >>> 16) & 255) * w11;
                float g = ((p00 >>> 8) & 255) * w00 + ((p10 >>> 8) & 255) * w10
                        + ((p01 >>> 8) & 255) * w01 + ((p11 >>> 8) & 255) * w11;
                float b = (p00 & 255) * w00 + (p10 & 255) * w10
                        + (p01 & 255) * w01 + (p11 & 255) * w11;

                int outIdx = (dstRow + padLeft + dx) * 3;
                outRgb[outIdx] = r * (1f / 255f);
                outRgb[outIdx + 1] = g * (1f / 255f);
                outRgb[outIdx + 2] = b * (1f / 255f);
            }
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
