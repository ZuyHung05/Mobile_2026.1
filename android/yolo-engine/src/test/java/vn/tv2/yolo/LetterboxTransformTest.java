package vn.tv2.yolo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LetterboxTransformTest {

    @Test
    public void square640HasUnitScaleAndZeroPadding() {
        LetterboxTransform lb = LetterboxTransform.compute(640, 640, 640);
        assertEquals(1.0f, lb.scale, 1e-6f);
        assertEquals(640, lb.resizedWidth);
        assertEquals(640, lb.resizedHeight);
        assertEquals(0, lb.padLeft);
        assertEquals(0, lb.padTop);
    }

    @Test
    public void landscape1280x720LetterboxesWithVerticalPadding() {
        LetterboxTransform lb = LetterboxTransform.compute(1280, 720, 640);
        assertEquals(0.5f, lb.scale, 1e-6f);
        assertEquals(640, lb.resizedWidth);
        assertEquals(360, lb.resizedHeight);
        assertEquals(0, lb.padLeft);
        assertEquals(140, lb.padTop);

        // Center of 640x640 image (320, 320) with box 100x50 maps to center of 1280x720 (640, 360) with box 200x100
        BoxF pixelBox = lb.toOriginalBox(320f, 320f, 100f, 50f, false);
        assertNotNull(pixelBox);
        assertEquals(540f, pixelBox.left, 1e-3f);
        assertEquals(310f, pixelBox.top, 1e-3f);
        assertEquals(740f, pixelBox.right, 1e-3f);
        assertEquals(410f, pixelBox.bottom, 1e-3f);

        // Same box expressed in normalized [0, 1] coords
        BoxF normBox = lb.toOriginalBox(0.5f, 0.5f, 100f / 640f, 50f / 640f, true);
        assertNotNull(normBox);
        assertEquals(pixelBox.left, normBox.left, 1e-3f);
        assertEquals(pixelBox.top, normBox.top, 1e-3f);
        assertEquals(pixelBox.right, normBox.right, 1e-3f);
        assertEquals(pixelBox.bottom, normBox.bottom, 1e-3f);
    }

    @Test
    public void portrait480x800ClipsOverflowAndRejectsOutOfFrameBoxes() {
        LetterboxTransform lb = LetterboxTransform.compute(480, 800, 640);
        assertEquals(0.8f, lb.scale, 1e-6f);
        assertEquals(384, lb.resizedWidth);
        assertEquals(640, lb.resizedHeight);
        assertEquals(128, lb.padLeft);
        assertEquals(0, lb.padTop);

        BoxF clipped = lb.toOriginalBox(128f, 320f, 400f, 900f, false);
        assertNotNull(clipped);
        assertEquals(0f, clipped.left, 1e-4f);
        assertEquals(0f, clipped.top, 1e-4f);
        assertTrue(clipped.right <= 480f);
        assertEquals(800f, clipped.bottom, 1e-4f);

        // Box entirely inside left letterbox padding area -> null after clipping
        assertNull(lb.toOriginalBox(30f, 320f, 20f, 40f, false));
    }

    @Test
    public void letterboxRgbFillsPadWith114AndNormalizesImagePixels() {
        int w = 4;
        int h = 2;
        int target = 4;
        // Solid red image (255, 0, 0)
        int[] pixels = new int[w * h];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFFFF0000;
        }
        LetterboxTransform lb = LetterboxTransform.compute(w, h, target);
        float[] out = new float[target * target * 3];
        lb.letterboxArgbToFloatRgb(pixels, out);

        // Row 0 is top padding -> 114/255
        assertEquals(LetterboxTransform.PAD_NORM, out[0], 1e-5f);
        assertEquals(LetterboxTransform.PAD_NORM, out[1], 1e-5f);
        assertEquals(LetterboxTransform.PAD_NORM, out[2], 1e-5f);

        // Row padTop is image data -> (1.0, 0.0, 0.0)
        int imgOffset = (lb.padTop * target + lb.padLeft) * 3;
        assertEquals(1.0f, out[imgOffset], 1e-5f);
        assertEquals(0.0f, out[imgOffset + 1], 1e-5f);
        assertEquals(0.0f, out[imgOffset + 2], 1e-5f);
    }
}
