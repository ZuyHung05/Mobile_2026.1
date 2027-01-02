package vn.tv2.yolo;

/**
 * Pure-Java axis-aligned bounding box in original image pixel coordinates.
 * Enables deterministic JVM unit testing without Android RectF stubs.
 */
public final class BoxF {
    public final float left;
    public final float top;
    public final float right;
    public final float bottom;

    public BoxF(float left, float top, float right, float bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    public float width() {
        return Math.max(0f, right - left);
    }

    public float height() {
        return Math.max(0f, bottom - top);
    }

    public float area() {
        return width() * height();
    }

    public boolean isValid() {
        return Float.isFinite(left) && Float.isFinite(top)
                && Float.isFinite(right) && Float.isFinite(bottom)
                && right > left && bottom > top;
    }

    public static float iou(BoxF a, BoxF b) {
        float x1 = Math.max(a.left, b.left);
        float y1 = Math.max(a.top, b.top);
        float x2 = Math.min(a.right, b.right);
        float y2 = Math.min(a.bottom, b.bottom);
        float inter = Math.max(0f, x2 - x1) * Math.max(0f, y2 - y1);
        if (inter <= 0f) return 0f;
        float union = a.area() + b.area() - inter;
        return union > 0f ? inter / union : 0f;
    }

    @Override
    public String toString() {
        return "BoxF[" + left + ", " + top + ", " + right + ", " + bottom + "]";
    }
}
