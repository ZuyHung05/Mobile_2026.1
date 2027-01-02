package vn.tv2.yolo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MapResult {
    public final MapKind kind;
    public final MapMetrics before;
    public final MapMetrics after;
    public final int sampleCount;
    public final List<ClassMapResult> perClass;
    public final List<DegradationMapResult> perDegradation;

    public MapResult(
            MapKind kind,
            MapMetrics before,
            MapMetrics after,
            int sampleCount,
            List<ClassMapResult> perClass,
            List<DegradationMapResult> perDegradation) {
        this.kind = kind;
        this.before = before;
        this.after = after;
        this.sampleCount = sampleCount;
        this.perClass = perClass == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(perClass));
        this.perDegradation = perDegradation == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(perDegradation));
    }
}
