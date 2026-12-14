package vn.tv2.yolo;

/**
 * Immutable runtime configuration for {@link YoloEngine}.
 * Kept identical across before/after images during mAP evaluation.
 */
public final class YoloConfig {
    public static final int INPUT_SIZE = 640;
    public static final int DEFAULT_MAX_DETECTIONS = 100;
    public static final int DEFAULT_NUM_THREADS = 4;
    public static final float DEFAULT_CONF_THRESHOLD = 0.25f;
    public static final float DEFAULT_IOU_THRESHOLD = 0.45f;
    public static final float DEFAULT_MASK_THRESHOLD = 0.50f;
    public static final int DEFAULT_MASK_ALPHA = 110;

    public final float confThreshold;
    public final float iouThreshold;
    public final float maskThreshold;
    public final int maxDetections;
    public final int numThreads;
    public final int maskAlpha;

    private YoloConfig(Builder builder) {
        this.confThreshold = builder.confThreshold;
        this.iouThreshold = builder.iouThreshold;
        this.maskThreshold = builder.maskThreshold;
        this.maxDetections = builder.maxDetections;
        this.numThreads = builder.numThreads;
        this.maskAlpha = builder.maskAlpha;
    }

    public static YoloConfig defaults() {
        return new Builder().build();
    }

    public static final class Builder {
        private float confThreshold = DEFAULT_CONF_THRESHOLD;
        private float iouThreshold = DEFAULT_IOU_THRESHOLD;
        private float maskThreshold = DEFAULT_MASK_THRESHOLD;
        private int maxDetections = DEFAULT_MAX_DETECTIONS;
        private int numThreads = DEFAULT_NUM_THREADS;
        private int maskAlpha = DEFAULT_MASK_ALPHA;

        public Builder confThreshold(float value) {
            if (!Float.isFinite(value) || value <= 0f || value >= 1f) {
                throw new IllegalArgumentException("confThreshold must be in (0, 1): " + value);
            }
            this.confThreshold = value;
            return this;
        }

        public Builder iouThreshold(float value) {
            if (!Float.isFinite(value) || value <= 0f || value >= 1f) {
                throw new IllegalArgumentException("iouThreshold must be in (0, 1): " + value);
            }
            this.iouThreshold = value;
            return this;
        }

        public Builder maskThreshold(float value) {
            if (!Float.isFinite(value) || value <= 0f || value >= 1f) {
                throw new IllegalArgumentException("maskThreshold must be in (0, 1): " + value);
            }
            this.maskThreshold = value;
            return this;
        }

        public Builder maxDetections(int value) {
            if (value <= 0) {
                throw new IllegalArgumentException("maxDetections must be positive: " + value);
            }
            this.maxDetections = value;
            return this;
        }

        public Builder numThreads(int value) {
            if (value <= 0) {
                throw new IllegalArgumentException("numThreads must be positive: " + value);
            }
            this.numThreads = value;
            return this;
        }

        public Builder maskAlpha(int value) {
            if (value < 1 || value > 255) {
                throw new IllegalArgumentException("maskAlpha must be in [1, 255]: " + value);
            }
            this.maskAlpha = value;
            return this;
        }

        public YoloConfig build() {
            return new YoloConfig(this);
        }
    }
}
