package vn.tv2.yolo;

import android.graphics.Bitmap;

public final class GroundTruthMask {
    public final int classId;
    public final Bitmap mask;

    public GroundTruthMask(int classId, Bitmap mask) {
        if (mask == null) throw new IllegalArgumentException("mask is required");
        this.classId = classId;
        this.mask = mask;
    }
}
