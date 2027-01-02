package vn.tv2.yolo;

import android.graphics.Bitmap;
import android.graphics.RectF;

/**
 * Instance segmentation output aligned 1:1 with TV3's YoloContract.kt & YoloOverlay.kt:
 * - {@code box} is in original image pixel coordinates, clipped to [0, width] x [0, height].
 * - {@code mask} is an ARGB_8888 Bitmap matching original input dimensions where foreground
 *   pixels have semi-transparent per-class color (alpha != 0) and background is 0x00000000.
 * - Caller owns {@code mask} and may recycle it after rendering.
 */
public final class Segmentation {
    public final RectF box;
    public final int classId;
    public final String label;
    public final float confidence;
    public final Bitmap mask;

    public Segmentation(RectF box, int classId, String label, float confidence, Bitmap mask) {
        if (box == null || label == null || mask == null) {
            throw new IllegalArgumentException("box, label, and mask are required");
        }
        this.box = new RectF(box);
        this.classId = classId;
        this.label = label;
        this.confidence = confidence;
        this.mask = mask;
    }
}
