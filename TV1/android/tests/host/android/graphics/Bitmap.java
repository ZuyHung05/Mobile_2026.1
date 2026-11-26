package android.graphics;
import java.util.Arrays;
public class Bitmap {
    public enum Config { ARGB_8888, HARDWARE }
    private final int width, height;
    private final int[] pixels;
    private final Config config;
    private boolean recycled;
    private Bitmap(int width, int height, Config config) { this.width = width; this.height = height; this.config = config; this.pixels = new int[width * height]; }
    public static Bitmap createBitmap(int width, int height, Config config) { return new Bitmap(width, height, config); }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public boolean isRecycled() { return recycled; }
    public Config getConfig() { return config; }
    public Bitmap copy(Config target, boolean mutable) {
        Bitmap result = new Bitmap(width, height, target);
        System.arraycopy(pixels, 0, result.pixels, 0, pixels.length);
        return result;
    }
    public void recycle() { recycled = true; }
    public void eraseColor(int color) { Arrays.fill(pixels, color); }
    public void getPixels(int[] dst, int offset, int stride, int x, int y, int w, int h) {
        if (config == Config.HARDWARE) throw new IllegalStateException("Hardware bitmap cannot be read directly");
        for (int row = 0; row < h; row++) System.arraycopy(pixels, (y + row) * width + x, dst, offset + row * stride, w);
    }
    public void setPixels(int[] src, int offset, int stride, int x, int y, int w, int h) {
        for (int row = 0; row < h; row++) System.arraycopy(src, offset + row * stride, pixels, (y + row) * width + x, w);
    }
    public int getPixel(int x, int y) { return pixels[y * width + x]; }
}
