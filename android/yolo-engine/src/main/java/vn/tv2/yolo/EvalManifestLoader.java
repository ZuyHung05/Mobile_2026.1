package vn.tv2.yolo;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Loads TV2 evaluation dataset manifests produced by {@code tools/yolo/prepare_eval_dataset.py}.
 * Parsing logic ({@link #parseManifest(String)}) is pure Java for deterministic JVM unit tests.
 */
public final class EvalManifestLoader {
    private EvalManifestLoader() {}

    public static final class BoxSpec {
        public final int classId;
        public final BoxF box;

        public BoxSpec(int classId, BoxF box) {
            this.classId = classId;
            this.box = box;
        }
    }

    public static final class MaskSpec {
        public final int classId;
        public final String maskPath;

        public MaskSpec(int classId, String maskPath) {
            this.classId = classId;
            this.maskPath = maskPath;
        }
    }

    public static final class SampleEntry {
        public final String id;
        public final String degradation;
        public final int width;
        public final int height;
        public final String beforePath;
        public final String afterPath;
        public final List<BoxSpec> boxes;
        public final List<MaskSpec> masks;

        public SampleEntry(
                String id,
                String degradation,
                int width,
                int height,
                String beforePath,
                String afterPath,
                List<BoxSpec> boxes,
                List<MaskSpec> masks) {
            this.id = id;
            this.degradation = degradation;
            this.width = width;
            this.height = height;
            this.beforePath = beforePath;
            this.afterPath = afterPath;
            this.boxes = Collections.unmodifiableList(boxes);
            this.masks = Collections.unmodifiableList(masks);
        }
    }

    public static final class Manifest {
        public final int schemaVersion;
        public final String datasetType;
        public final List<SampleEntry> samples;

        public Manifest(int schemaVersion, String datasetType, List<SampleEntry> samples) {
            this.schemaVersion = schemaVersion;
            this.datasetType = datasetType;
            this.samples = Collections.unmodifiableList(samples);
        }
    }

    public static Manifest parseManifest(String jsonText) throws IOException {
        if (jsonText == null || jsonText.trim().isEmpty()) {
            throw new IOException("Manifest JSON is empty");
        }
        try {
            JSONObject root = new JSONObject(jsonText);
            int schemaVersion = root.optInt("schema_version", 1);
            String datasetType = root.optString("dataset_type", "unknown");
            JSONArray samplesArr = root.getJSONArray("samples");
            List<SampleEntry> entries = new ArrayList<>(samplesArr.length());

            for (int i = 0; i < samplesArr.length(); i++) {
                JSONObject s = samplesArr.getJSONObject(i);
                String id = s.getString("id");
                String degradation = s.optString("degradation", "unknown");
                int width = s.getInt("width");
                int height = s.getInt("height");
                if (width <= 0 || height <= 0) {
                    throw new IOException("Invalid sample dimensions for " + id + ": " + width + "x" + height);
                }
                String beforePath = s.getString("before_path");
                String afterPath = s.optString("after_path", "");

                List<BoxSpec> boxes = new ArrayList<>();
                JSONArray boxArr = s.optJSONArray("ground_truth_boxes");
                if (boxArr != null) {
                    for (int b = 0; b < boxArr.length(); b++) {
                        JSONObject bo = boxArr.getJSONObject(b);
                        int classId = bo.getInt("class_id");
                        JSONArray coords = bo.getJSONArray("box");
                        if (coords.length() != 4) continue;
                        float x1 = clamp((float) coords.getDouble(0), 0f, width);
                        float y1 = clamp((float) coords.getDouble(1), 0f, height);
                        float x2 = clamp((float) coords.getDouble(2), 0f, width);
                        float y2 = clamp((float) coords.getDouble(3), 0f, height);
                        BoxF box = new BoxF(x1, y1, x2, y2);
                        if (box.isValid()) {
                            boxes.add(new BoxSpec(classId, box));
                        }
                    }
                }

                List<MaskSpec> masks = new ArrayList<>();
                JSONArray maskArr = s.optJSONArray("ground_truth_masks");
                if (maskArr != null) {
                    for (int m = 0; m < maskArr.length(); m++) {
                        JSONObject mo = maskArr.getJSONObject(m);
                        int classId = mo.getInt("class_id");
                        String maskPath = mo.getString("mask_path");
                        if (!maskPath.trim().isEmpty()) {
                            masks.add(new MaskSpec(classId, maskPath));
                        }
                    }
                }

                entries.add(new SampleEntry(id, degradation, width, height, beforePath, afterPath, boxes, masks));
            }
            return new Manifest(schemaVersion, datasetType, entries);
        } catch (JSONException e) {
            throw new IOException("Malformed evaluation manifest JSON: " + e.getMessage(), e);
        }
    }

    /**
     * Loads a fixed before/after evaluation dataset from a filesystem directory containing
     * {@code manifest.json}. Useful for standalone TV2 evaluation or Android device storage tests.
     */
    public static List<Sample> loadFromDirectory(File datasetDir) throws IOException {
        File manifestFile = new File(datasetDir, "manifest.json");
        String text = readStreamUtf8(new FileInputStream(manifestFile));
        Manifest manifest = parseManifest(text);
        List<Sample> samples = new ArrayList<>(manifest.samples.size());
        for (SampleEntry entry : manifest.samples) {
            Bitmap before = decodeFileArgb(new File(datasetDir, entry.beforePath));
            Bitmap after = decodeFileArgb(new File(datasetDir, entry.afterPath));
            List<GroundTruthBox> gtBoxes = toGtBoxes(entry.boxes);
            List<GroundTruthMask> gtMasks = new ArrayList<>(entry.masks.size());
            for (MaskSpec ms : entry.masks) {
                gtMasks.add(new GroundTruthMask(ms.classId, decodeFileArgb(new File(datasetDir, ms.maskPath))));
            }
            samples.add(new Sample(entry.id, entry.degradation, before, after, gtBoxes, gtMasks));
        }
        return samples;
    }

    public static List<Sample> loadFromAssets(AssetManager assets, String assetRootDir) throws IOException {
        String prefix = assetRootDir.endsWith("/") ? assetRootDir : (assetRootDir + "/");
        String text = readStreamUtf8(assets.open(prefix + "manifest.json"));
        Manifest manifest = parseManifest(text);
        List<Sample> samples = new ArrayList<>(manifest.samples.size());
        for (SampleEntry entry : manifest.samples) {
            Bitmap before = decodeAssetArgb(assets, prefix + entry.beforePath);
            Bitmap after = decodeAssetArgb(assets, prefix + entry.afterPath);
            List<GroundTruthBox> gtBoxes = toGtBoxes(entry.boxes);
            List<GroundTruthMask> gtMasks = new ArrayList<>(entry.masks.size());
            for (MaskSpec ms : entry.masks) {
                gtMasks.add(new GroundTruthMask(ms.classId, decodeAssetArgb(assets, prefix + ms.maskPath)));
            }
            samples.add(new Sample(entry.id, entry.degradation, before, after, gtBoxes, gtMasks));
        }
        return samples;
    }

    private static List<GroundTruthBox> toGtBoxes(List<BoxSpec> specs) {
        List<GroundTruthBox> out = new ArrayList<>(specs.size());
        for (BoxSpec b : specs) {
            out.add(new GroundTruthBox(b.classId, new RectF(b.box.left, b.box.top, b.box.right, b.box.bottom)));
        }
        return out;
    }

    private static Bitmap decodeFileArgb(File file) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bmp == null) throw new IOException("Cannot decode bitmap: " + file.getAbsolutePath());
        return bmp;
    }

    private static Bitmap decodeAssetArgb(AssetManager assets, String path) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream in = assets.open(path)) {
            Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
            if (bmp == null) throw new IOException("Cannot decode asset bitmap: " + path);
            return bmp;
        }
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = input.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
