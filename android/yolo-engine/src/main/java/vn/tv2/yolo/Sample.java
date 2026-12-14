package vn.tv2.yolo;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Paired before/after sample with ground truth boxes and/or masks for mAP evaluation.
 */
public final class Sample {
    public final String id;
    public final String degradation;
    public final Bitmap before;
    public final Bitmap after;
    public final List<GroundTruthBox> groundTruthBoxes;
    public final List<GroundTruthMask> groundTruthMasks;

    public Sample(
            String id,
            Bitmap before,
            Bitmap after,
            List<GroundTruthBox> groundTruthBoxes,
            List<GroundTruthMask> groundTruthMasks) {
        this(id, "unknown", before, after, groundTruthBoxes, groundTruthMasks);
    }

    public Sample(
            String id,
            String degradation,
            Bitmap before,
            Bitmap after,
            List<GroundTruthBox> groundTruthBoxes,
            List<GroundTruthMask> groundTruthMasks) {
        if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("id is required");
        if (before == null || after == null) throw new IllegalArgumentException("before and after bitmaps are required");
        this.id = id;
        this.degradation = (degradation == null || degradation.trim().isEmpty()) ? "unknown" : degradation;
        this.before = before;
        this.after = after;
        this.groundTruthBoxes = groundTruthBoxes == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(groundTruthBoxes));
        this.groundTruthMasks = groundTruthMasks == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(groundTruthMasks));
    }
}
