package vn.tv2.yolo;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class YoloDecoderTest {

    @Test
    public void decodeDetectionsAppliesPerClassNmsAndConfidenceThreshold() {
        List<String> labels = Arrays.asList("person", "car", "dog");
        int channels = 4 + labels.size();
        int anchors = 4;
        float[] pred = new float[channels * anchors];

        // Anchor 0: person @ (320, 320, 200, 200), conf 0.90 (normalized)
        setAnchor(pred, anchors, 0, 0.5f, 0.5f, 200f / 640f, 200f / 640f, 0, 0.90f);
        // Anchor 1: overlapping person (same class, lower conf 0.70) -> suppressed by NMS
        setAnchor(pred, anchors, 1, 0.51f, 0.50f, 200f / 640f, 200f / 640f, 0, 0.70f);
        // Anchor 2: overlapping car (DIFFERENT class, conf 0.80) -> KEPT (per-class NMS)
        setAnchor(pred, anchors, 2, 0.50f, 0.50f, 200f / 640f, 200f / 640f, 1, 0.80f);
        // Anchor 3: dog below threshold (conf 0.15) -> filtered out
        setAnchor(pred, anchors, 3, 0.25f, 0.25f, 100f / 640f, 100f / 640f, 2, 0.15f);

        LetterboxTransform lb = LetterboxTransform.compute(640, 640, 640);
        List<YoloDecoder.DecodedDetection> dets = YoloDecoder.decodeDetections(
                pred, channels, anchors, lb, labels, YoloConfig.defaults());

        assertEquals(2, dets.size());
        assertEquals(0, dets.get(0).classId);
        assertEquals("person", dets.get(0).label);
        assertEquals(0.90f, dets.get(0).confidence, 1e-5f);
        assertEquals(220f, dets.get(0).box.left, 1e-2f);
        assertEquals(420f, dets.get(0).box.right, 1e-2f);

        assertEquals(1, dets.get(1).classId);
        assertEquals("car", dets.get(1).label);
        assertEquals(0.80f, dets.get(1).confidence, 1e-5f);
    }

    @Test
    public void decodeSegmentationsUpsamplesProtoAndCropsStrictlyToPredictedBox() {
        List<String> labels = Arrays.asList("person", "car");
        int numClasses = labels.size();
        int channels = 4 + numClasses + YoloDecoder.MASK_COEFF_COUNT;
        int anchors = 1;
        float[] pred = new float[channels * anchors];

        // Box in original 64x64 image (scaled to 640x640): [16, 16, 48, 48] -> center 0.5, size 0.5
        setAnchor(pred, anchors, 0, 0.5f, 0.5f, 0.5f, 0.5f, 0, 0.92f);
        // Mask coeff[0] = +6.0 so positive proto channel 0 activates sigmoid > 0.99
        pred[(4 + numClasses) * anchors] = 6.0f;

        int protoH = 16;
        int protoW = 16;
        int protoC = YoloDecoder.MASK_COEFF_COUNT;
        float[] protos = new float[protoH * protoW * protoC];
        // Set proto channel 0 = +1.0 EVERYWHERE (including outside the box) to verify strict box cropping.
        for (int i = 0; i < protoH * protoW; i++) {
            protos[i * protoC] = 1.0f;
        }

        LetterboxTransform lb = LetterboxTransform.compute(64, 64, 640);
        List<YoloDecoder.DecodedSegmentation> segs = YoloDecoder.decodeSegmentations(
                pred, channels, anchors, protos, protoH, protoW, protoC, lb, labels, YoloConfig.defaults());

        assertEquals(1, segs.size());
        BinaryMask mask = segs.get(0).mask;
        assertEquals(64, mask.width);
        assertEquals(64, mask.height);

        // Inside box [16..47] x [16..47] must be true; outside box must be strictly false.
        assertTrue(mask.get(32, 32));
        assertTrue(mask.get(16, 16));
        assertFalse(mask.get(5, 5));
        assertFalse(mask.get(60, 60));
        assertEquals(32 * 32, mask.foregroundCount());
    }

    private static void setAnchor(
            float[] pred,
            int anchors,
            int a,
            float cx,
            float cy,
            float bw,
            float bh,
            int classId,
            float score) {
        pred[a] = cx;
        pred[anchors + a] = cy;
        pred[2 * anchors + a] = bw;
        pred[3 * anchors + a] = bh;
        pred[(4 + classId) * anchors + a] = score;
    }
}
