package vn.tv2.yolo;

public final class MapMetrics {
    public final float map50;
    public final float map50_95;

    public MapMetrics(float map50, float map50_95) {
        this.map50 = map50;
        this.map50_95 = map50_95;
    }

    @Override
    public String toString() {
        return "MapMetrics{map50=" + map50 + ", map50_95=" + map50_95 + "}";
    }
}
