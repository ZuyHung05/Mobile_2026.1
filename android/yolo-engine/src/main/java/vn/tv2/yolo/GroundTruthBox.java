package vn.tv2.yolo;

import android.graphics.RectF;

public final class GroundTruthBox {
    public final int classId;
    public final RectF box;

    public GroundTruthBox(int classId, RectF box) {
        if (box == null) throw new IllegalArgumentException("box is required");
        this.classId = classId;
        this.box = new RectF(box);
    }
}
