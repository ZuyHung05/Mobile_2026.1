package vn.tv2.yolo;

public final class ClassMapResult {
    public final int classId;
    public final String label;
    public final MapMetrics before;
    public final MapMetrics after;
    public final int groundTruthInstances;

    public ClassMapResult(
            int classId,
            String label,
            MapMetrics before,
            MapMetrics after,
            int groundTruthInstances) {
        this.classId = classId;
        this.label = label;
        this.before = before;
        this.after = after;
        this.groundTruthInstances = groundTruthInstances;
    }
}
