package vn.tv1.consumer;
import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import vn.tv1.restoration.RestorationEngine;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class IntegrationTest {
    @Test public void consumerRunsCpuModel() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Bitmap input = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        input.eraseColor(0xff536781);
        try (RestorationEngine engine = new RestorationEngine(context, RestorationEngine.Backend.CPU)) {
            RestorationEngine.Result result = engine.restore(input, RestorationEngine.Task.DENOISING);
            assertEquals(RestorationEngine.Backend.CPU, result.backend);
            assertEquals(1, result.bitmap.getWidth());
            assertEquals(1, result.bitmap.getHeight());
            assertEquals(255, result.bitmap.getPixel(0, 0) >>> 24);
            result.bitmap.recycle();
        }
        input.recycle();
    }
}
