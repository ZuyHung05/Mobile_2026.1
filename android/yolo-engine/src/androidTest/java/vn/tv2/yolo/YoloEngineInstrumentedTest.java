package vn.tv2.yolo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.RectF;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
public class YoloEngineInstrumentedTest {

    private Context targetContext() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private Bitmap loadTestAsset(String fileName) throws Exception {
        Context testCtx = InstrumentationRegistry.getInstrumentation().getContext();
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream in = testCtx.getAssets().open("yolo_test_images/" + fileName)) {
            Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
            assertNotNull("Failed to decode test asset: " + fileName, bmp);
            return bmp;
        }
    }

    private JSONObject loadBaselineRef() throws Exception {
        Context testCtx = InstrumentationRegistry.getInstrumentation().getContext();
        try (InputStream in = testCtx.getAssets().open("yolo_baseline_ref.json");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void detectRunsIndependentlyOnAndroidCpuAndMatchesDesktopBaseline() throws Exception {
        Bitmap input = loadTestAsset("deblurring_full_input.png");
        JSONObject ref = loadBaselineRef().getJSONObject("deblurring_full_input.png");
        JSONArray refDets = ref.getJSONArray("detections");

        try (YoloEngine engine = new YoloEngine(targetContext())) {
            assertEquals(80, engine.getLabels().size());
            assertEquals("person", engine.getLabels().get(0));

            List<Detection> detections = engine.detect(input);
            assertNotNull(detections);
            assertEquals("Detection count must match desktop TFLite baseline", refDets.length(), detections.size());

            for (int i = 0; i < detections.size(); i++) {
                Detection d = detections.get(i);
                assertTrue("box.left >= 0", d.box.left >= 0f);
                assertTrue("box.top >= 0", d.box.top >= 0f);
                assertTrue("box.right <= width", d.box.right <= input.getWidth());
                assertTrue("box.bottom <= height", d.box.bottom <= input.getHeight());
                assertTrue("left < right", d.box.left < d.box.right);
                assertTrue("top < bottom", d.box.top < d.box.bottom);
                assertTrue("conf >= threshold", d.confidence >= engine.getConfig().confThreshold);
                assertTrue("conf <= 1", d.confidence <= 1f);

                // Match against desktop baseline box (IoU >= 0.95 & same class)
                JSONObject exp = refDets.getJSONObject(i);
                assertEquals(exp.getInt("class_id"), d.classId);
                JSONArray eb = exp.getJSONArray("box");
                BoxF expBox = new BoxF(
                        (float) eb.getDouble(0), (float) eb.getDouble(1),
                        (float) eb.getDouble(2), (float) eb.getDouble(3));
                BoxF actBox = new BoxF(d.box.left, d.box.top, d.box.right, d.box.bottom);
                assertTrue("Android vs Desktop Box IoU must be >= 0.95, got " + BoxF.iou(expBox, actBox),
                        BoxF.iou(expBox, actBox) >= 0.95f);
            }
        } finally {
            input.recycle();
        }
    }

    @Test
    public void segmentRunsIndependentlyAndMatchesDesktopBaseline() throws Exception {
        Bitmap input = loadTestAsset("deblurring_full_input.png");
        JSONObject ref = loadBaselineRef().getJSONObject("deblurring_full_input.png");
        JSONArray refSegs = ref.getJSONArray("segmentations");

        try (YoloEngine engine = new YoloEngine(targetContext())) {
            List<Segmentation> segs = engine.segment(input);
            assertNotNull(segs);
            assertEquals("Segmentation count must match desktop TFLite baseline", refSegs.length(), segs.size());
            for (int i = 0; i < segs.size(); i++) {
                Segmentation s = segs.get(i);
                assertEquals(input.getWidth(), s.mask.getWidth());
                assertEquals(input.getHeight(), s.mask.getHeight());
                assertEquals(Bitmap.Config.ARGB_8888, s.mask.getConfig());
                assertTrue(s.box.left >= 0f && s.box.right <= input.getWidth());
                assertTrue(s.box.top >= 0f && s.box.bottom <= input.getHeight());

                JSONObject exp = refSegs.getJSONObject(i);
                assertEquals(exp.getInt("class_id"), s.classId);
                int[] px = new int[s.mask.getWidth() * s.mask.getHeight()];
                s.mask.getPixels(px, 0, s.mask.getWidth(), 0, 0, s.mask.getWidth(), s.mask.getHeight());
                int fgCount = BinaryMask.fromArgbAlpha(px, s.mask.getWidth(), s.mask.getHeight()).foregroundCount();
                int expFg = exp.getInt("mask_foreground_pixels");
                assertTrue("Foreground mask pixels should match desktop baseline closely: " + fgCount + " vs " + expFg,
                        Math.abs(fgCount - expFg) <= Math.max(250, (int) (expFg * 0.05)));
                s.mask.recycle();
            }
        } finally {
            input.recycle();
        }
    }

    @Test
    public void enforcesThreadAffinityAndIdempotentClose() throws Exception {
        Bitmap bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        YoloEngine engine = new YoloEngine(targetContext());
        try {
            AtomicReference<Throwable> crossThreadError = new AtomicReference<>();
            Thread other = new Thread(() -> {
                try {
                    engine.detect(bmp);
                } catch (Throwable t) {
                    crossThreadError.set(t);
                }
            });
            other.start();
            other.join();
            assertTrue("Calling detect on wrong thread must throw IllegalStateException",
                    crossThreadError.get() instanceof IllegalStateException);

            // Idempotent close on owner thread
            engine.close();
            engine.close();

            try {
                engine.detect(bmp);
                fail("Calling detect after close must throw IllegalStateException");
            } catch (IllegalStateException expected) {
                // expected
            }
        } finally {
            bmp.recycle();
        }
    }

    @Test
    public void evaluateDetectionAndSegmentationComputeRealSeparateMetricsOnAndroid() throws Exception {
        Bitmap before = loadTestAsset("deblurring_full_input.png");
        Bitmap after = before.copy(Bitmap.Config.ARGB_8888, false);
        Bitmap gtMaskBmp = Bitmap.createBitmap(before.getWidth(), before.getHeight(), Bitmap.Config.ARGB_8888);
        // Synthetic non-empty GT mask region for smoke verification of end-to-end Android evaluation
        for (int y = 10; y < Math.min(80, before.getHeight()); y++) {
            for (int x = 10; x < Math.min(80, before.getWidth()); x++) {
                gtMaskBmp.setPixel(x, y, Color.argb(255, 255, 255, 255));
            }
        }

        try (YoloEngine engine = new YoloEngine(targetContext())) {
            Sample sample = new Sample(
                    "smoke_pair_1",
                    "deblurring",
                    before,
                    after,
                    Collections.singletonList(new GroundTruthBox(0, new RectF(10f, 10f, 80f, 80f))),
                    Collections.singletonList(new GroundTruthMask(0, gtMaskBmp)));

            MapResult boxMap = engine.evaluateDetection(Collections.singletonList(sample));
            MapResult maskMap = engine.evaluateSegmentation(Collections.singletonList(sample));

            assertEquals(MapKind.BOX, boxMap.kind);
            assertEquals(MapKind.MASK, maskMap.kind);
            assertEquals(1, boxMap.sampleCount);
            assertEquals(1, maskMap.sampleCount);
            assertTrue(boxMap.before.map50 >= 0f && boxMap.before.map50 <= 1f);
            assertTrue(boxMap.after.map50_95 >= 0f && boxMap.after.map50_95 <= 1f);
            assertTrue(maskMap.before.map50 >= 0f && maskMap.before.map50 <= 1f);
            assertTrue(maskMap.after.map50_95 >= 0f && maskMap.after.map50_95 <= 1f);
            assertEquals(1, boxMap.perDegradation.size());
            assertEquals("deblurring", boxMap.perDegradation.get(0).degradation);
        } finally {
            before.recycle();
            after.recycle();
            gtMaskBmp.recycle();
        }
    }
}
