package vn.tv2.yolo;

/**
 * Pure-Java binary foreground mask matching original image dimensions.
 * Used for exact pixel-level Mask IoU evaluation independent of bounding boxes.
 */
public final class BinaryMask {
    public final int width;
    public final int height;
    private final boolean[] data;

    public BinaryMask(int width, int height, boolean[] data) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Mask dimensions must be positive: " + width + "x" + height);
        }
        if (data == null || data.length != width * height) {
            throw new IllegalArgumentException("Mask buffer length mismatch");
        }
        this.width = width;
        this.height = height;
        this.data = data;
    }

    public boolean get(int x, int y) {
        return data[y * width + x];
    }

    public boolean[] rawData() {
        return data;
    }

    public int foregroundCount() {
        int count = 0;
        for (boolean v : data) {
            if (v) count++;
        }
        return count;
    }

    public static BinaryMask fromArgbAlpha(int[] pixels, int width, int height) {
        if (pixels == null || pixels.length != width * height) {
            throw new IllegalArgumentException("Pixel buffer length mismatch");
        }
        boolean[] mask = new boolean[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            mask[i] = ((pixels[i] >>> 24) & 0xFF) != 0;
        }
        return new BinaryMask(width, height, mask);
    }

    public static BinaryMask fromRect(int width, int height, int x1, int y1, int x2, int y2) {
        boolean[] mask = new boolean[width * height];
        int cx1 = Math.max(0, Math.min(width, x1));
        int cy1 = Math.max(0, Math.min(height, y1));
        int cx2 = Math.max(0, Math.min(width, x2));
        int cy2 = Math.max(0, Math.min(height, y2));
        for (int y = cy1; y < cy2; y++) {
            int row = y * width;
            for (int x = cx1; x < cx2; x++) {
                mask[row + x] = true;
            }
        }
        return new BinaryMask(width, height, mask);
    }

    public static float iou(BinaryMask a, BinaryMask b) {
        if (a.width != b.width || a.height != b.height) {
            throw new IllegalArgumentException(
                    "Mask dimensions must match for IoU: " + a.width + "x" + a.height
                            + " vs " + b.width + "x" + b.height);
        }
        long intersection = 0L;
        long union = 0L;
        boolean[] da = a.data;
        boolean[] db = b.data;
        for (int i = 0; i < da.length; i++) {
            boolean va = da[i];
            boolean vb = db[i];
            if (va && vb) intersection++;
            if (va || vb) union++;
        }
        return union > 0L ? (float) ((double) intersection / (double) union) : 0f;
    }
}
