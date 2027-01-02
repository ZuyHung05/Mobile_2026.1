package vn.tv2.yolo;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;

import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * TV2 YOLO Detection, Instance Segmentation & COCO mAP Evaluation engine (LiteRT 1.4.2 CPU).
 *
 * Lifecycle contract (aligned 1:1 with TV3's YoloRunner & YoloContract):
 * - Must be created, called, and closed on the exact same worker thread.
 * - Not safe for concurrent use across threads.
 * - {@link #close()} is idempotent; calling inference/evaluation after close throws {@link IllegalStateException}.
 * - Detection and Segmentation interpreters initialize lazily so running either task independently
 *   only loads its own TFLite model into memory.
 */
public final class YoloEngine implements AutoCloseable {
    public static final String DETECTION_ASSET_PATH = "yolo/yolov8n-fp32.tflite";
    public static final String SEGMENTATION_ASSET_PATH = "yolo/yolov8n-seg-fp32.tflite";
    public static final String LABELS_ASSET_PATH = "yolo/coco_labels.txt";

    private static final int[] MASK_PALETTE_RGB = {
        0x1565C0, 0x2E7D32, 0xC62828, 0x6A1B9A,
        0xEF6C00, 0x00838F, 0xAD1457, 0x283593,
        0x558B2F, 0xD84315, 0x0277BD, 0x4527A0
    };

    private final Context context;
    private final YoloConfig config;
    private final Thread ownerThread;
    private final List<String> labels;
    private final float[] rgbScratch;
    private final ByteBuffer inputBuffer;

    private Interpreter detectInterpreter;
    private int detChannels;
    private int detAnchors;
    private ByteBuffer detOutputBuffer;
    private float[] detOutputFloat;

    private Interpreter segmentInterpreter;
    private int segPredOutputIdx = -1;
    private int segProtoOutputIdx = -1;
    private int segChannels;
    private int segAnchors;
    private int protoH;
    private int protoW;
    private int protoC;
    private ByteBuffer segPredBuffer;
    private ByteBuffer segProtoBuffer;
    private float[] segPredFloat;
    private float[] segProtoFloat;

    private boolean closed;

    public YoloEngine(Context context) throws IOException {
        this(context, YoloConfig.defaults());
    }

    public YoloEngine(Context context, YoloConfig config) throws IOException {
        if (context == null || config == null) {
            throw new IllegalArgumentException("Context and YoloConfig are required");
        }
        this.context = context.getApplicationContext();
        this.config = config;
        this.ownerThread = Thread.currentThread();
        this.labels = Collections.unmodifiableList(loadLabels(this.context));
        if (this.labels.isEmpty()) {
            throw new IOException("Empty class labels asset: " + LABELS_ASSET_PATH);
        }
        int inputFloats = YoloConfig.INPUT_SIZE * YoloConfig.INPUT_SIZE * 3;
        this.rgbScratch = new float[inputFloats];
        this.inputBuffer = ByteBuffer.allocateDirect(inputFloats * Float.BYTES)
                .order(ByteOrder.nativeOrder());
    }

    public List<String> getLabels() {
        return labels;
    }

    public YoloConfig getConfig() {
        return config;
    }

    /**
     * Runs YOLOv8n object detection on {@code bitmap}.
     * Returned bounding boxes are in original pixel coordinates clipped to [0, width] x [0, height].
     */
    public List<Detection> detect(Bitmap bitmap) {
        checkUsable();
        validateBitmap(bitmap);
        ensureDetectionInterpreter();

        LetterboxTransform letterbox = prepareInputBuffer(bitmap);
        detOutputBuffer.rewind();
        detectInterpreter.run(inputBuffer, detOutputBuffer);
        detOutputBuffer.rewind();
        detOutputBuffer.asFloatBuffer().get(detOutputFloat);

        List<YoloDecoder.DecodedDetection> decoded = YoloDecoder.decodeDetections(
                detOutputFloat, detChannels, detAnchors, letterbox, labels, config);
        if (decoded.isEmpty()) {
            return Collections.emptyList();
        }
        List<Detection> results = new ArrayList<>(decoded.size());
        for (YoloDecoder.DecodedDetection d : decoded) {
            results.add(new Detection(
                    new RectF(d.box.left, d.box.top, d.box.right, d.box.bottom),
                    d.classId,
                    d.label,
                    d.confidence));
        }
        return results;
    }

    /**
     * Runs YOLOv8n-seg instance segmentation independently on {@code bitmap}.
     * Each returned {@link Segmentation#mask} is an ARGB_8888 Bitmap matching the input image size
     * with translucent per-class foreground pixels (alpha != 0) and transparent background (0).
     */
    public List<Segmentation> segment(Bitmap bitmap) {
        checkUsable();
        validateBitmap(bitmap);
        List<YoloDecoder.DecodedSegmentation> decoded = segmentDecoded(bitmap);
        if (decoded.isEmpty()) {
            return Collections.emptyList();
        }
        List<Segmentation> results = new ArrayList<>(decoded.size());
        for (YoloDecoder.DecodedSegmentation s : decoded) {
            Bitmap maskBitmap = renderMaskBitmap(s.mask, s.classId, config.maskAlpha);
            results.add(new Segmentation(
                    new RectF(s.box.left, s.box.top, s.box.right, s.box.bottom),
                    s.classId,
                    s.label,
                    s.confidence,
                    maskBitmap));
        }
        return results;
    }

    /**
     * Evaluates Box mAP (@0.5 and @0.5:0.95) on paired before/after samples using the exact
     * same YOLOv8n detection model and thresholds for both sides.
     */
    public MapResult evaluateDetection(List<Sample> samples) {
        checkUsable();
        if (samples == null || samples.isEmpty()) {
            throw new IllegalArgumentException("Evaluation samples must not be empty");
        }
        ensureDetectionInterpreter();

        List<CocoMapEvaluator.BoxEvalItem> evalItems = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            if (sample == null) throw new IllegalArgumentException("Sample must not be null");
            validateBitmap(sample.before);
            validateBitmap(sample.after);

            List<CocoMapEvaluator.GtBox> gtBoxes = new ArrayList<>(sample.groundTruthBoxes.size());
            for (GroundTruthBox gt : sample.groundTruthBoxes) {
                BoxF box = new BoxF(gt.box.left, gt.box.top, gt.box.right, gt.box.bottom);
                if (box.isValid()) {
                    gtBoxes.add(new CocoMapEvaluator.GtBox(gt.classId, box));
                }
            }

            List<CocoMapEvaluator.PredBox> beforePred = toPredBoxes(detectDecoded(sample.before));
            List<CocoMapEvaluator.PredBox> afterPred = toPredBoxes(detectDecoded(sample.after));
            evalItems.add(new CocoMapEvaluator.BoxEvalItem(
                    sample.id, sample.degradation, gtBoxes, beforePred, afterPred));
        }
        return CocoMapEvaluator.evaluateBoxes(evalItems, labels);
    }

    /**
     * Evaluates Mask mAP (@0.5 and @0.5:0.95) on paired before/after samples using the exact
     * same YOLOv8n-seg model and pixel-level Mask IoU (completely separate from Box mAP).
     */
    public MapResult evaluateSegmentation(List<Sample> samples) {
        checkUsable();
        if (samples == null || samples.isEmpty()) {
            throw new IllegalArgumentException("Evaluation samples must not be empty");
        }
        ensureSegmentationInterpreter();

        List<CocoMapEvaluator.MaskEvalItem> evalItems = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            if (sample == null) throw new IllegalArgumentException("Sample must not be null");
            validateBitmap(sample.before);
            validateBitmap(sample.after);

            List<CocoMapEvaluator.GtMask> gtMasks = new ArrayList<>(sample.groundTruthMasks.size());
            for (GroundTruthMask gt : sample.groundTruthMasks) {
                validateBitmap(gt.mask);
                gtMasks.add(new CocoMapEvaluator.GtMask(gt.classId, bitmapAlphaToBinaryMask(gt.mask)));
            }

            // Use BinaryMask directly (avoids allocating/holding full ARGB_8888 Bitmaps in RAM).
            List<CocoMapEvaluator.PredMask> beforePred = toPredMasks(segmentDecoded(sample.before));
            List<CocoMapEvaluator.PredMask> afterPred = toPredMasks(segmentDecoded(sample.after));
            evalItems.add(new CocoMapEvaluator.MaskEvalItem(
                    sample.id, sample.degradation, gtMasks, beforePred, afterPred));
        }
        return CocoMapEvaluator.evaluateMasks(evalItems, labels);
    }

    private List<YoloDecoder.DecodedDetection> detectDecoded(Bitmap bitmap) {
        LetterboxTransform letterbox = prepareInputBuffer(bitmap);
        detOutputBuffer.rewind();
        detectInterpreter.run(inputBuffer, detOutputBuffer);
        detOutputBuffer.rewind();
        detOutputBuffer.asFloatBuffer().get(detOutputFloat);
        return YoloDecoder.decodeDetections(
                detOutputFloat, detChannels, detAnchors, letterbox, labels, config);
    }

    private List<YoloDecoder.DecodedSegmentation> segmentDecoded(Bitmap bitmap) {
        ensureSegmentationInterpreter();
        LetterboxTransform letterbox = prepareInputBuffer(bitmap);
        segPredBuffer.rewind();
        segProtoBuffer.rewind();

        Object[] inputs = new Object[] { inputBuffer };
        Map<Integer, Object> outputs = new HashMap<>();
        outputs.put(segPredOutputIdx, segPredBuffer);
        outputs.put(segProtoOutputIdx, segProtoBuffer);
        segmentInterpreter.runForMultipleInputsOutputs(inputs, outputs);

        segPredBuffer.rewind();
        segPredBuffer.asFloatBuffer().get(segPredFloat);
        segProtoBuffer.rewind();
        segProtoBuffer.asFloatBuffer().get(segProtoFloat);

        return YoloDecoder.decodeSegmentations(
                segPredFloat,
                segChannels,
                segAnchors,
                segProtoFloat,
                protoH,
                protoW,
                protoC,
                letterbox,
                labels,
                config);
    }

    private LetterboxTransform prepareInputBuffer(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = readArgbPixels(bitmap);
        LetterboxTransform letterbox = LetterboxTransform.compute(width, height, YoloConfig.INPUT_SIZE);
        letterbox.letterboxArgbToFloatRgb(pixels, rgbScratch);
        inputBuffer.rewind();
        inputBuffer.asFloatBuffer().put(rgbScratch);
        inputBuffer.rewind();
        return letterbox;
    }

    private static int[] readArgbPixels(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[Math.multiplyExact(width, height)];
        Bitmap readable = bitmap;
        if (bitmap.getConfig() == Bitmap.Config.HARDWARE) {
            readable = bitmap.copy(Bitmap.Config.ARGB_8888, false);
            if (readable == null) {
                throw new IllegalStateException("Cannot copy HARDWARE bitmap to CPU memory");
            }
        }
        try {
            readable.getPixels(pixels, 0, width, 0, 0, width, height);
        } finally {
            if (readable != bitmap) {
                readable.recycle();
            }
        }
        return pixels;
    }

    private static BinaryMask bitmapAlphaToBinaryMask(Bitmap bitmap) {
        int[] pixels = readArgbPixels(bitmap);
        return BinaryMask.fromArgbAlpha(pixels, bitmap.getWidth(), bitmap.getHeight());
    }

    private static Bitmap renderMaskBitmap(BinaryMask mask, int classId, int alpha) {
        int rgb = MASK_PALETTE_RGB[Math.floorMod(classId, MASK_PALETTE_RGB.length)];
        int fgColor = Color.argb(alpha, (rgb >>> 16) & 0xFF, (rgb >>> 8) & 0xFF, rgb & 0xFF);
        boolean[] data = mask.rawData();
        int[] pixels = new int[data.length];
        for (int i = 0; i < data.length; i++) {
            pixels[i] = data[i] ? fgColor : 0x00000000;
        }
        Bitmap out = Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ARGB_8888);
        out.setPixels(pixels, 0, mask.width, 0, 0, mask.width, mask.height);
        return out;
    }

    private static List<CocoMapEvaluator.PredBox> toPredBoxes(List<YoloDecoder.DecodedDetection> decoded) {
        List<CocoMapEvaluator.PredBox> list = new ArrayList<>(decoded.size());
        for (YoloDecoder.DecodedDetection d : decoded) {
            list.add(new CocoMapEvaluator.PredBox(d.classId, d.confidence, d.box));
        }
        return list;
    }

    private static List<CocoMapEvaluator.PredMask> toPredMasks(List<YoloDecoder.DecodedSegmentation> decoded) {
        List<CocoMapEvaluator.PredMask> list = new ArrayList<>(decoded.size());
        for (YoloDecoder.DecodedSegmentation s : decoded) {
            list.add(new CocoMapEvaluator.PredMask(s.classId, s.confidence, s.mask));
        }
        return list;
    }

    private void ensureDetectionInterpreter() {
        if (detectInterpreter != null) return;
        Interpreter interpreter = null;
        try {
            ByteBuffer model = mapAssetModel(DETECTION_ASSET_PATH);
            Interpreter.Options options = new Interpreter.Options().setNumThreads(config.numThreads);
            interpreter = new Interpreter(model, options);
            interpreter.allocateTensors();

            validateInputTensor(interpreter, DETECTION_ASSET_PATH);
            if (interpreter.getOutputTensorCount() != 1) {
                throw new IllegalStateException("Expected 1 output tensor for YOLOv8n detection");
            }
            int[] outShape = interpreter.getOutputTensor(0).shape();
            if (interpreter.getOutputTensor(0).dataType() != DataType.FLOAT32
                    || outShape.length != 3 || outShape[0] != 1 || outShape[1] != 4 + labels.size()) {
                throw new IllegalStateException("Unexpected detection output shape: " + Arrays.toString(outShape));
            }
            detChannels = outShape[1];
            detAnchors = outShape[2];
            int count = detChannels * detAnchors;
            detOutputBuffer = ByteBuffer.allocateDirect(count * Float.BYTES).order(ByteOrder.nativeOrder());
            detOutputFloat = new float[count];
            detectInterpreter = interpreter;
        } catch (IOException e) {
            if (interpreter != null) interpreter.close();
            throw new IllegalStateException("Cannot load YOLOv8n detection model: " + e.getMessage(), e);
        } catch (RuntimeException | LinkageError e) {
            if (interpreter != null) interpreter.close();
            throw e;
        }
    }

    private void ensureSegmentationInterpreter() {
        if (segmentInterpreter != null) return;
        Interpreter interpreter = null;
        try {
            ByteBuffer model = mapAssetModel(SEGMENTATION_ASSET_PATH);
            Interpreter.Options options = new Interpreter.Options().setNumThreads(config.numThreads);
            interpreter = new Interpreter(model, options);
            interpreter.allocateTensors();

            validateInputTensor(interpreter, SEGMENTATION_ASSET_PATH);
            if (interpreter.getOutputTensorCount() != 2) {
                throw new IllegalStateException("Expected 2 output tensors for YOLOv8n-seg");
            }

            segPredOutputIdx = -1;
            segProtoOutputIdx = -1;
            int expectedPredChannels = 4 + labels.size() + YoloDecoder.MASK_COEFF_COUNT;
            for (int i = 0; i < 2; i++) {
                if (interpreter.getOutputTensor(i).dataType() != DataType.FLOAT32) {
                    throw new IllegalStateException("Segmentation output tensor must be FLOAT32");
                }
                int[] shape = interpreter.getOutputTensor(i).shape();
                if (shape.length == 3 && shape[0] == 1 && shape[1] == expectedPredChannels) {
                    segPredOutputIdx = i;
                    segChannels = shape[1];
                    segAnchors = shape[2];
                } else if (shape.length == 4 && shape[0] == 1 && shape[3] == YoloDecoder.MASK_COEFF_COUNT) {
                    segProtoOutputIdx = i;
                    protoH = shape[1];
                    protoW = shape[2];
                    protoC = shape[3];
                }
            }
            if (segPredOutputIdx < 0 || segProtoOutputIdx < 0) {
                throw new IllegalStateException("Unexpected YOLOv8n-seg output tensor shapes");
            }

            int predCount = segChannels * segAnchors;
            int protoCount = protoH * protoW * protoC;
            segPredBuffer = ByteBuffer.allocateDirect(predCount * Float.BYTES).order(ByteOrder.nativeOrder());
            segProtoBuffer = ByteBuffer.allocateDirect(protoCount * Float.BYTES).order(ByteOrder.nativeOrder());
            segPredFloat = new float[predCount];
            segProtoFloat = new float[protoCount];
            segmentInterpreter = interpreter;
        } catch (IOException e) {
            if (interpreter != null) interpreter.close();
            throw new IllegalStateException("Cannot load YOLOv8n-seg model: " + e.getMessage(), e);
        } catch (RuntimeException | LinkageError e) {
            if (interpreter != null) interpreter.close();
            throw e;
        }
    }

    private static void validateInputTensor(Interpreter interpreter, String assetPath) {
        if (interpreter.getInputTensorCount() != 1) {
            throw new IllegalStateException("Expected 1 input tensor for " + assetPath);
        }
        int[] shape = interpreter.getInputTensor(0).shape();
        if (interpreter.getInputTensor(0).dataType() != DataType.FLOAT32
                || !Arrays.equals(shape, new int[] { 1, YoloConfig.INPUT_SIZE, YoloConfig.INPUT_SIZE, 3 })) {
            throw new IllegalStateException(
                    "Unexpected input tensor for " + assetPath + ": " + Arrays.toString(shape));
        }
    }

    private ByteBuffer mapAssetModel(String assetPath) throws IOException {
        try {
            AssetFileDescriptor fd = context.getAssets().openFd(assetPath);
            try (FileInputStream in = fd.createInputStream()) {
                return in.getChannel()
                        .map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength())
                        .order(ByteOrder.nativeOrder());
            } finally {
                fd.close();
            }
        } catch (IOException e) {
            throw new IOException(
                    "Cannot map " + assetPath + ". Ensure .tflite files are packaged uncompressed (noCompress += \"tflite\").",
                    e);
        }
    }

    private static List<String> loadLabels(Context context) throws IOException {
        List<String> out = new ArrayList<>();
        try (InputStream in = context.getAssets().open(LABELS_ASSET_PATH);
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    out.add(trimmed);
                }
            }
        }
        return out;
    }

    private void checkUsable() {
        checkOwnerThread();
        if (closed) {
            throw new IllegalStateException("YoloEngine is closed");
        }
    }

    private void checkOwnerThread() {
        if (Thread.currentThread() != ownerThread) {
            throw new IllegalStateException(
                    "YoloEngine must be created, used, and closed on the same thread (owner="
                            + ownerThread.getName() + ", current=" + Thread.currentThread().getName() + ")");
        }
    }

    private static void validateBitmap(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            throw new IllegalArgumentException("Valid non-recycled Bitmap is required");
        }
        if (bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            throw new IllegalArgumentException(
                    "Bitmap dimensions must be positive: " + bitmap.getWidth() + "x" + bitmap.getHeight());
        }
    }

    @Override
    public void close() {
        checkOwnerThread();
        if (closed) return;
        closed = true;
        if (detectInterpreter != null) {
            detectInterpreter.close();
            detectInterpreter = null;
        }
        if (segmentInterpreter != null) {
            segmentInterpreter.close();
            segmentInterpreter = null;
        }
    }
}
