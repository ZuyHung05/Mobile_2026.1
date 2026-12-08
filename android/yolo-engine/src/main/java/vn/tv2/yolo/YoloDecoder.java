package vn.tv2.yolo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java decoder for Ultralytics YOLOv8n Detection ([1, 4+C, N]) and
 * YOLOv8n-seg Instance Segmentation ([1, 4+C+32, N] + proto [1, 160, 160, 32]).
 */
public final class YoloDecoder {
    public static final int MASK_COEFF_COUNT = 32;

    private YoloDecoder() {}

    public static final class DecodedDetection {
        public final BoxF box;
        public final int classId;
        public final String label;
        public final float confidence;
        final float[] maskCoeffs;

        DecodedDetection(BoxF box, int classId, String label, float confidence, float[] maskCoeffs) {
            this.box = box;
            this.classId = classId;
            this.label = label;
            this.confidence = confidence;
            this.maskCoeffs = maskCoeffs;
        }
    }

    public static final class DecodedSegmentation {
        public final BoxF box;
        public final int classId;
        public final String label;
        public final float confidence;
        public final BinaryMask mask;

        DecodedSegmentation(BoxF box, int classId, String label, float confidence, BinaryMask mask) {
            this.box = box;
            this.classId = classId;
            this.label = label;
            this.confidence = confidence;
            this.mask = mask;
        }
    }

    /**
     * Decodes a flattened channel-first [channels, anchors] YOLOv8 detection tensor.
     */
    public static List<DecodedDetection> decodeDetections(
            float[] predChannelFirst,
            int channels,
            int anchors,
            LetterboxTransform letterbox,
            List<String> labels,
            YoloConfig config) {
        int numClasses = labels.size();
        if (channels < 4 + numClasses) {
            throw new IllegalArgumentException(
                    "Unexpected detection channels=" + channels + " for numClasses=" + numClasses);
        }
        return decodeCandidatesAndNms(
                predChannelFirst, channels, anchors, numClasses, false, letterbox, labels, config);
    }

    /**
     * Decodes flattened YOLOv8-seg predictions [4+C+32, anchors] and NHWC prototypes [protoH, protoW, 32]
     * into original-image bounding boxes and binary instance masks cropped to each predicted box.
     */
    public static List<DecodedSegmentation> decodeSegmentations(
            float[] predChannelFirst,
            int channels,
            int anchors,
            float[] protosHwc,
            int protoH,
            int protoW,
            int protoC,
            LetterboxTransform letterbox,
            List<String> labels,
            YoloConfig config) {
        int numClasses = labels.size();
        if (channels != 4 + numClasses + MASK_COEFF_COUNT || protoC != MASK_COEFF_COUNT) {
            throw new IllegalArgumentException(
                    "Unexpected segmentation tensor shape: predChannels=" + channels
                            + ", protoC=" + protoC + ", numClasses=" + numClasses);
        }
        if (protosHwc == null || protosHwc.length != protoH * protoW * protoC) {
            throw new IllegalArgumentException("Prototype mask buffer length mismatch");
        }

        List<DecodedDetection> kept = decodeCandidatesAndNms(
                predChannelFirst, channels, anchors, numClasses, true, letterbox, labels, config);
        if (kept.isEmpty()) {
            return Collections.emptyList();
        }

        float gainX = (float) protoW / letterbox.targetSize;
        float gainY = (float) protoH / letterbox.targetSize;
        float px0 = letterbox.padLeft * gainX;
        float py0 = letterbox.padTop * gainY;
        float pValidW = letterbox.origWidth * letterbox.scale * gainX;
        float pValidH = letterbox.origHeight * letterbox.scale * gainY;

        float[] protoProbs = new float[protoH * protoW];
        List<DecodedSegmentation> results = new ArrayList<>(kept.size());

        for (DecodedDetection det : kept) {
            float[] coeffs = det.maskCoeffs;
            // Compute sigmoid(protos . coeffs) in proto space [protoH, protoW]
            for (int i = 0; i < protoH * protoW; i++) {
                int base = i * protoC;
                float sum = 0f;
                for (int k = 0; k < protoC; k++) {
                    sum += protosHwc[base + k] * coeffs[k];
                }
                protoProbs[i] = sigmoid(sum);
            }

            BinaryMask mask = upsampleAndCropMask(
                    protoProbs,
                    protoW,
                    protoH,
                    letterbox.origWidth,
                    letterbox.origHeight,
                    px0,
                    py0,
                    pValidW,
                    pValidH,
                    det.box,
                    config.maskThreshold);
            results.add(new DecodedSegmentation(det.box, det.classId, det.label, det.confidence, mask));
        }

        return results;
    }

    private static List<DecodedDetection> decodeCandidatesAndNms(
            float[] pred,
            int channels,
            int anchors,
            int numClasses,
            boolean extractMaskCoeffs,
            LetterboxTransform letterbox,
            List<String> labels,
            YoloConfig config) {
        if (pred == null || pred.length != channels * anchors) {
            throw new IllegalArgumentException("Prediction buffer length mismatch");
        }

        // Auto-detect normalized [0, 1] vs pixel [0, 640] coordinates from box channels 0..3.
        float maxCoord = 0f;
        int coordLimit = 4 * anchors;
        for (int i = 0; i < coordLimit; i++) {
            float v = Math.abs(pred[i]);
            if (Float.isFinite(v) && v > maxCoord) {
                maxCoord = v;
            }
        }
        boolean normalized = maxCoord <= 2.0f;

        Map<Integer, List<DecodedDetection>> perClass = new HashMap<>();
        int maskOffset = 4 + numClasses;

        for (int a = 0; a < anchors; a++) {
            int bestClass = -1;
            float bestScore = config.confThreshold;
            for (int c = 0; c < numClasses; c++) {
                float score = pred[(4 + c) * anchors + a];
                if (Float.isFinite(score) && score >= bestScore) {
                    bestScore = score;
                    bestClass = c;
                }
            }
            if (bestClass < 0) continue;

            float cx = pred[a];
            float cy = pred[anchors + a];
            float bw = pred[2 * anchors + a];
            float bh = pred[3 * anchors + a];
            BoxF box = letterbox.toOriginalBox(cx, cy, bw, bh, normalized);
            if (box == null) continue;

            float[] coeffs = null;
            if (extractMaskCoeffs) {
                coeffs = new float[MASK_COEFF_COUNT];
                for (int k = 0; k < MASK_COEFF_COUNT; k++) {
                    coeffs[k] = pred[(maskOffset + k) * anchors + a];
                }
            }

            String label = (bestClass >= 0 && bestClass < labels.size())
                    ? labels.get(bestClass)
                    : ("class_" + bestClass);
            perClass.computeIfAbsent(bestClass, ignored -> new ArrayList<>())
                    .add(new DecodedDetection(box, bestClass, label, bestScore, coeffs));
        }

        if (perClass.isEmpty()) {
            return Collections.emptyList();
        }

        Comparator<DecodedDetection> byConfDesc = (a, b) -> Float.compare(b.confidence, a.confidence);
        List<DecodedDetection> kept = new ArrayList<>();

        for (List<DecodedDetection> classList : perClass.values()) {
            classList.sort(byConfDesc);
            List<DecodedDetection> selected = new ArrayList<>();
            for (DecodedDetection cand : classList) {
                boolean suppressed = false;
                for (DecodedDetection prev : selected) {
                    if (BoxF.iou(cand.box, prev.box) > config.iouThreshold) {
                        suppressed = true;
                        break;
                    }
                }
                if (!suppressed) {
                    selected.add(cand);
                }
            }
            kept.addAll(selected);
        }

        kept.sort(byConfDesc);
        if (kept.size() > config.maxDetections) {
            return new ArrayList<>(kept.subList(0, config.maxDetections));
        }
        return kept;
    }

    private static BinaryMask upsampleAndCropMask(
            float[] protoProbs,
            int protoW,
            int protoH,
            int origW,
            int origH,
            float px0,
            float py0,
            float pValidW,
            float pValidH,
            BoxF box,
            float maskThreshold) {
        boolean[] mask = new boolean[origW * origH];
        int x1 = Math.max(0, (int) Math.floor(box.left));
        int y1 = Math.max(0, (int) Math.floor(box.top));
        int x2 = Math.min(origW, (int) Math.ceil(box.right));
        int y2 = Math.min(origH, (int) Math.ceil(box.bottom));
        if (x2 <= x1 || y2 <= y1) {
            return new BinaryMask(origW, origH, mask);
        }

        float invOrigW = 1f / origW;
        float invOrigH = 1f / origH;
        int maxPx = protoW - 1;
        int maxPy = protoH - 1;

        for (int y = y1; y < y2; y++) {
            float py = ((y + 0.5f) * invOrigH) * pValidH + py0 - 0.5f;
            int iy0 = (int) Math.floor(py);
            float wy = py - iy0;
            if (iy0 < 0) {
                iy0 = 0;
                wy = 0f;
            }
            int iy1 = Math.min(iy0 + 1, maxPy);
            if (iy0 >= maxPy) {
                iy0 = maxPy;
                iy1 = maxPy;
                wy = 0f;
            }
            float wy0 = 1f - wy;
            int pRow0 = iy0 * protoW;
            int pRow1 = iy1 * protoW;
            int outRow = y * origW;

            for (int x = x1; x < x2; x++) {
                float px = ((x + 0.5f) * invOrigW) * pValidW + px0 - 0.5f;
                int ix0 = (int) Math.floor(px);
                float wx = px - ix0;
                if (ix0 < 0) {
                    ix0 = 0;
                    wx = 0f;
                }
                int ix1 = Math.min(ix0 + 1, maxPx);
                if (ix0 >= maxPx) {
                    ix0 = maxPx;
                    ix1 = maxPx;
                    wx = 0f;
                }
                float wx0 = 1f - wx;

                float prob = protoProbs[pRow0 + ix0] * (wx0 * wy0)
                        + protoProbs[pRow0 + ix1] * (wx * wy0)
                        + protoProbs[pRow1 + ix0] * (wx0 * wy)
                        + protoProbs[pRow1 + ix1] * (wx * wy);
                mask[outRow + x] = prob >= maskThreshold;
            }
        }
        return new BinaryMask(origW, origH, mask);
    }

    private static float sigmoid(float x) {
        if (x >= 30f) return 1f;
        if (x <= -30f) return 0f;
        return (float) (1.0 / (1.0 + Math.exp(-x)));
    }
}
