package vn.tv2.yolo;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;

public class EvalManifestLoaderTest {

    @Test
    public void parsesValidManifestAndClipsOutOfBoundsBoxes() throws Exception {
        String json = "{"
                + "\"schema_version\": 1,"
                + "\"dataset_type\": \"supplementary_coco_val2017_degraded\","
                + "\"samples\": [{"
                + "  \"id\": \"denoising_01\","
                + "  \"degradation\": \"denoising\","
                + "  \"width\": 100,"
                + "  \"height\": 80,"
                + "  \"before_path\": \"before/denoising_01.png\","
                + "  \"after_path\": \"after/denoising_01.png\","
                + "  \"ground_truth_boxes\": ["
                + "    {\"class_id\": 0, \"box\": [-10, 5, 120, 95]},"
                + "    {\"class_id\": 2, \"box\": [50, 50, 50, 60]}"
                + "  ],"
                + "  \"ground_truth_masks\": ["
                + "    {\"class_id\": 0, \"mask_path\": \"gt_masks/m0.png\"}"
                + "  ]"
                + "}]"
                + "}";

        EvalManifestLoader.Manifest manifest = EvalManifestLoader.parseManifest(json);
        assertEquals(1, manifest.schemaVersion);
        assertEquals(1, manifest.samples.size());

        EvalManifestLoader.SampleEntry s = manifest.samples.get(0);
        assertEquals("denoising_01", s.id);
        assertEquals("denoising", s.degradation);
        // Second degenerate box (x1 == x2) must be dropped; first box clipped to [0, 100] x [5, 80]
        assertEquals(1, s.boxes.size());
        assertEquals(0f, s.boxes.get(0).box.left, 1e-4f);
        assertEquals(5f, s.boxes.get(0).box.top, 1e-4f);
        assertEquals(100f, s.boxes.get(0).box.right, 1e-4f);
        assertEquals(80f, s.boxes.get(0).box.bottom, 1e-4f);
        assertEquals(1, s.masks.size());
        assertEquals("gt_masks/m0.png", s.masks.get(0).maskPath);
    }

    @Test(expected = IOException.class)
    public void rejectsMalformedJson() throws Exception {
        EvalManifestLoader.parseManifest("{not valid json");
    }

    @Test(expected = IOException.class)
    public void rejectsNonPositiveDimensions() throws Exception {
        String json = "{\"samples\": [{\"id\":\"bad\",\"width\":0,\"height\":100,\"before_path\":\"a.png\"}]}";
        EvalManifestLoader.parseManifest(json);
    }
}
