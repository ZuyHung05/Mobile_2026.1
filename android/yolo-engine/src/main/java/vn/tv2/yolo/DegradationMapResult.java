package vn.tv2.yolo;

public final class DegradationMapResult {
    public final String degradation;
    public final int sampleCount;
    public final MapMetrics before;
    public final MapMetrics after;

    public DegradationMapResult(
            String degradation,
            int sampleCount,
            MapMetrics before,
            MapMetrics after) {
        this.degradation = degradation;
        this.sampleCount = sampleCount;
        this.before = before;
        this.after = after;
    }
}
