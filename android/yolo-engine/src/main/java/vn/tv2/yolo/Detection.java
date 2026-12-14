package vn.tv2.yolo;

import android.graphics.Bitmap;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Public API models aligned 1:1 with TV3's YoloContract.kt. */
public final class Detection {
    public final RectF box;
    public final int classId;
    public final String label;
    public final float confidence;

    public Detection(RectF box, int classId, String label, float confidence) {
        if (box == null || label == null) {
            throw new IllegalArgumentException("box and label are required");
        }
        this.box = new RectF(box);
        this.classId = classId;
        this.label = label;
        this.confidence = confidence;
    }
}
