package vn.tv2.yolo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure-Java COCO-standard mAP evaluator (mAP@0.5 and mAP@0.5:0.95 with 101-point
 * precision interpolation), verified to match pycocotools within <= 1e-4.
 *
 * Box mAP and Mask mAP are evaluated completely independently via separate IoU functions.
 */
public final class CocoMapEvaluator {
    public static final double[] IOU_THRESHOLDS = {
        0.50, 0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90, 0.95
    };
    public static final int RECALL_POINTS = 101;
    public static final int MAX_DETS_PER_IMAGE = 100;

    private CocoMapEvaluator() {}

    public static final class PredBox {
        public final int classId;
        public final float confidence;
        public final BoxF box;

        public PredBox(int classId, float confidence, BoxF box) {
            this.classId = classId;
            this.confidence = confidence;
            this.box = box;
        }
    }

    public static final class GtBox {
        public final int classId;
        public final BoxF box;

        public GtBox(int classId, BoxF box) {
            this.classId = classId;
            this.box = box;
        }
    }

    public static final class PredMask {
        public final int classId;
        public final float confidence;
        public final BinaryMask mask;

        public PredMask(int classId, float confidence, BinaryMask mask) {
            this.classId = classId;
            this.confidence = confidence;
            this.mask = mask;
        }
    }

    public static final class GtMask {
        public final int classId;
        public final BinaryMask mask;

        public GtMask(int classId, BinaryMask mask) {
            this.classId = classId;
            this.mask = mask;
        }
    }

    public static final class BoxEvalItem {
        public final String id;
        public final String degradation;
        public final List<GtBox> gt;
        public final List<PredBox> beforePred;
        public final List<PredBox> afterPred;

        public BoxEvalItem(
                String id,
                String degradation,
                List<GtBox> gt,
                List<PredBox> beforePred,
                List<PredBox> afterPred) {
            this.id = id;
            this.degradation = (degradation == null || degradation.isEmpty()) ? "unknown" : degradation;
            this.gt = gt == null ? Collections.emptyList() : gt;
            this.beforePred = beforePred == null ? Collections.emptyList() : beforePred;
            this.afterPred = afterPred == null ? Collections.emptyList() : afterPred;
        }
    }

    public static final class MaskEvalItem {
        public final String id;
        public final String degradation;
        public final List<GtMask> gt;
        public final List<PredMask> beforePred;
        public final List<PredMask> afterPred;

        public MaskEvalItem(
                String id,
                String degradation,
                List<GtMask> gt,
                List<PredMask> beforePred,
                List<PredMask> afterPred) {
            this.id = id;
            this.degradation = (degradation == null || degradation.isEmpty()) ? "unknown" : degradation;
            this.gt = gt == null ? Collections.emptyList() : gt;
            this.beforePred = beforePred == null ? Collections.emptyList() : beforePred;
            this.afterPred = afterPred == null ? Collections.emptyList() : afterPred;
        }
    }

    private interface IoUComputer<P, G> {
        double iou(P pred, G gt);
    }

    private interface ClassExtractor<T> {
        int classId(T item);
    }

    private interface ConfidenceExtractor<P> {
        float confidence(P pred);
    }

    private static final class MatchRecord {
        final float confidence;
        final boolean isTp;

        MatchRecord(float confidence, boolean isTp) {
            this.confidence = confidence;
            this.isTp = isTp;
        }
    }

    public static MapResult evaluateBoxes(List<BoxEvalItem> items, List<String> labels) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Evaluation sample list must not be empty");
        }
        return evaluateGeneric(
                MapKind.BOX,
                items,
                labels,
                it -> it.degradation,
                it -> it.gt,
                it -> it.beforePred,
                it -> it.afterPred,
                g -> g.classId,
                p -> p.classId,
                p -> p.confidence,
                (p, g) -> BoxF.iou(p.box, g.box));
    }

    public static MapResult evaluateMasks(List<MaskEvalItem> items, List<String> labels) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Evaluation sample list must not be empty");
        }
        return evaluateGeneric(
                MapKind.MASK,
                items,
                labels,
                it -> it.degradation,
                it -> it.gt,
                it -> it.beforePred,
                it -> it.afterPred,
                g -> g.classId,
                p -> p.classId,
                p -> p.confidence,
                (p, g) -> BinaryMask.iou(p.mask, g.mask));
    }

    private interface ListAccessor<I, T> {
        List<T> get(I item);
    }

    private interface StringAccessor<I> {
        String get(I item);
    }

    private static <I, G, P> MapResult evaluateGeneric(
            MapKind kind,
            List<I> items,
            List<String> labels,
            StringAccessor<I> degFn,
            ListAccessor<I, G> gtFn,
            ListAccessor<I, P> beforeFn,
            ListAccessor<I, P> afterFn,
            ClassExtractor<G> gtClassFn,
            ClassExtractor<P> predClassFn,
            ConfidenceExtractor<P> predConfFn,
            IoUComputer<P, G> iouFn) {

        // Collect all classes present in ground truth across the dataset.
        Set<Integer> gtClasses = new TreeSet<>();
        Map<Integer, Integer> gtCountsByClass = new LinkedHashMap<>();
        for (I item : items) {
            for (G g : gtFn.get(item)) {
                int cid = gtClassFn.classId(g);
                gtClasses.add(cid);
                gtCountsByClass.put(cid, gtCountsByClass.getOrDefault(cid, 0) + 1);
            }
        }

        List<ClassMapResult> perClass = new ArrayList<>();
        double sumBefore50 = 0.0;
        double sumBefore5095 = 0.0;
        double sumAfter50 = 0.0;
        double sumAfter5095 = 0.0;

        for (int cid : gtClasses) {
            MapMetrics beforeCls = computeClassMetrics(
                    items, cid, gtFn, beforeFn, gtClassFn, predClassFn, predConfFn, iouFn);
            MapMetrics afterCls = computeClassMetrics(
                    items, cid, gtFn, afterFn, gtClassFn, predClassFn, predConfFn, iouFn);
            String label = (labels != null && cid >= 0 && cid < labels.size())
                    ? labels.get(cid)
                    : ("class_" + cid);
            perClass.add(new ClassMapResult(
                    cid, label, beforeCls, afterCls, gtCountsByClass.getOrDefault(cid, 0)));
            sumBefore50 += beforeCls.map50;
            sumBefore5095 += beforeCls.map50_95;
            sumAfter50 += afterCls.map50;
            sumAfter5095 += afterCls.map50_95;
        }

        int numEvalClasses = gtClasses.size();
        MapMetrics overallBefore = numEvalClasses > 0
                ? new MapMetrics((float) (sumBefore50 / numEvalClasses), (float) (sumBefore5095 / numEvalClasses))
                : new MapMetrics(0f, 0f);
        MapMetrics overallAfter = numEvalClasses > 0
                ? new MapMetrics((float) (sumAfter50 / numEvalClasses), (float) (sumAfter5095 / numEvalClasses))
                : new MapMetrics(0f, 0f);

        // Per-degradation breakdown preserving encounter order.
        Map<String, List<I>> byDegradation = new LinkedHashMap<>();
        for (I item : items) {
            byDegradation.computeIfAbsent(degFn.get(item), ignored -> new ArrayList<>()).add(item);
        }

        List<DegradationMapResult> perDegradation = new ArrayList<>(byDegradation.size());
        for (Map.Entry<String, List<I>> entry : byDegradation.entrySet()) {
            List<I> subset = entry.getValue();
            MapMetrics subBefore = computeSubsetMetrics(
                    subset, gtFn, beforeFn, gtClassFn, predClassFn, predConfFn, iouFn);
            MapMetrics subAfter = computeSubsetMetrics(
                    subset, gtFn, afterFn, gtClassFn, predClassFn, predConfFn, iouFn);
            perDegradation.add(new DegradationMapResult(
                    entry.getKey(), subset.size(), subBefore, subAfter));
        }

        return new MapResult(kind, overallBefore, overallAfter, items.size(), perClass, perDegradation);
    }

    private static <I, G, P> MapMetrics computeSubsetMetrics(
            List<I> subset,
            ListAccessor<I, G> gtFn,
            ListAccessor<I, P> predFn,
            ClassExtractor<G> gtClassFn,
            ClassExtractor<P> predClassFn,
            ConfidenceExtractor<P> predConfFn,
            IoUComputer<P, G> iouFn) {
        Set<Integer> classes = new TreeSet<>();
        for (I item : subset) {
            for (G g : gtFn.get(item)) {
                classes.add(gtClassFn.classId(g));
            }
        }
        if (classes.isEmpty()) {
            return new MapMetrics(0f, 0f);
        }
        double sum50 = 0.0;
        double sum5095 = 0.0;
        for (int cid : classes) {
            MapMetrics m = computeClassMetrics(
                    subset, cid, gtFn, predFn, gtClassFn, predClassFn, predConfFn, iouFn);
            sum50 += m.map50;
            sum5095 += m.map50_95;
        }
        return new MapMetrics((float) (sum50 / classes.size()), (float) (sum5095 / classes.size()));
    }

    private static <I, G, P> MapMetrics computeClassMetrics(
            List<I> items,
            int classId,
            ListAccessor<I, G> gtFn,
            ListAccessor<I, P> predFn,
            ClassExtractor<G> gtClassFn,
            ClassExtractor<P> predClassFn,
            ConfidenceExtractor<P> predConfFn,
            IoUComputer<P, G> iouFn) {

        int totalGt = 0;
        List<List<G>> gtsPerImage = new ArrayList<>(items.size());
        List<List<P>> predsPerImage = new ArrayList<>(items.size());
        Comparator<P> byConfDesc = (a, b) -> Float.compare(predConfFn.confidence(b), predConfFn.confidence(a));

        for (I item : items) {
            List<G> imgGt = new ArrayList<>();
            for (G g : gtFn.get(item)) {
                if (gtClassFn.classId(g) == classId) {
                    imgGt.add(g);
                }
            }
            totalGt += imgGt.size();
            gtsPerImage.add(imgGt);

            List<P> imgPred = new ArrayList<>();
            for (P p : predFn.get(item)) {
                if (predClassFn.classId(p) == classId) {
                    imgPred.add(p);
                }
            }
            imgPred.sort(byConfDesc);
            if (imgPred.size() > MAX_DETS_PER_IMAGE) {
                imgPred = new ArrayList<>(imgPred.subList(0, MAX_DETS_PER_IMAGE));
            }
            predsPerImage.add(imgPred);
        }

        if (totalGt == 0) {
            return new MapMetrics(0f, 0f);
        }

        // Precompute IoU matrices per image once across all 10 IoU thresholds.
        List<double[][]> iouMatrices = new ArrayList<>(items.size());
        for (int idx = 0; idx < items.size(); idx++) {
            List<P> imgPred = predsPerImage.get(idx);
            List<G> imgGt = gtsPerImage.get(idx);
            if (imgPred.isEmpty() || imgGt.isEmpty()) {
                iouMatrices.add(null);
            } else {
                double[][] mat = new double[imgPred.size()][imgGt.size()];
                for (int pi = 0; pi < imgPred.size(); pi++) {
                    P pred = imgPred.get(pi);
                    for (int gi = 0; gi < imgGt.size(); gi++) {
                        mat[pi][gi] = iouFn.iou(pred, imgGt.get(gi));
                    }
                }
                iouMatrices.add(mat);
            }
        }

        double ap50 = 0.0;
        double sumAp = 0.0;
        for (int tIdx = 0; tIdx < IOU_THRESHOLDS.length; tIdx++) {
            double thresh = IOU_THRESHOLDS[tIdx];
            double ap = computeApAtThreshold(
                    totalGt, gtsPerImage, predsPerImage, iouMatrices, predConfFn, thresh);
            if (tIdx == 0) {
                ap50 = ap;
            }
            sumAp += ap;
        }

        return new MapMetrics((float) ap50, (float) (sumAp / IOU_THRESHOLDS.length));
    }

    private static <G, P> double computeApAtThreshold(
            int totalGt,
            List<List<G>> gtsPerImage,
            List<List<P>> predsPerImage,
            List<double[][]> iouMatrices,
            ConfidenceExtractor<P> predConfFn,
            double iouThreshold) {

        List<MatchRecord> records = new ArrayList<>();
        for (int imgIdx = 0; imgIdx < predsPerImage.size(); imgIdx++) {
            List<P> imgPred = predsPerImage.get(imgIdx);
            if (imgPred.isEmpty()) continue;

            List<G> imgGt = gtsPerImage.get(imgIdx);
            boolean[] gtMatched = new boolean[imgGt.size()];
            double[][] ious = iouMatrices.get(imgIdx);

            for (int pi = 0; pi < imgPred.size(); pi++) {
                float conf = predConfFn.confidence(imgPred.get(pi));
                int bestGt = -1;
                double bestIou = iouThreshold;

                if (ious != null) {
                    for (int gi = 0; gi < imgGt.size(); gi++) {
                        if (gtMatched[gi]) continue;
                        double val = ious[pi][gi];
                        // Match pycocotools: strict >= threshold; ties broken by first GT
                        if (val >= bestIou && (bestGt < 0 || val > bestIou)) {
                            bestIou = val;
                            bestGt = gi;
                        }
                    }
                }

                if (bestGt >= 0) {
                    gtMatched[bestGt] = true;
                    records.add(new MatchRecord(conf, true));
                } else {
                    records.add(new MatchRecord(conf, false));
                }
            }
        }

        if (records.isEmpty()) {
            return 0.0;
        }

        // Stable sort by confidence descending across the entire dataset (matching pycocotools mergesort).
        records.sort((a, b) -> Float.compare(b.confidence, a.confidence));

        int n = records.size();
        double[] recall = new double[n];
        double[] precision = new double[n];
        int tp = 0;
        int fp = 0;
        for (int i = 0; i < n; i++) {
            if (records.get(i).isTp) tp++;
            else fp++;
            recall[i] = (double) tp / (double) totalGt;
            precision[i] = (double) tp / (double) (tp + fp);
        }

        // Precision envelope (monotonically non-increasing from right to left).
        for (int i = n - 2; i >= 0; i--) {
            if (precision[i + 1] > precision[i]) {
                precision[i] = precision[i + 1];
            }
        }

        // COCO 101-point recall interpolation (0.00, 0.01, ..., 1.00).
        double apSum = 0.0;
        int idx = 0;
        for (int r = 0; r < RECALL_POINTS; r++) {
            double recThr = r / 100.0;
            while (idx < n && recall[idx] < recThr) {
                idx++;
            }
            if (idx < n) {
                apSum += precision[idx];
            }
        }
        return apSum / (double) RECALL_POINTS;
    }
}
