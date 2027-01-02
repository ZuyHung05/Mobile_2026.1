package vn.tv2.yolo;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class CocoMapEvaluatorTest {

    @Test
    public void matchesPycocotoolsReferenceFixturesWithin1e4() throws Exception {
        String jsonText = readResource("/map_reference_fixtures.json");
        JSONObject root = new JSONObject(jsonText);
        JSONArray scenarios = root.getJSONArray("scenarios");
        assertTrue("Expected reference scenarios from pycocotools", scenarios.length() >= 5);

        List<String> labels = Arrays.asList("cls_0", "cls_1", "cls_2");

        for (int s = 0; s < scenarios.length(); s++) {
            JSONObject sc = scenarios.getJSONObject(s);
            String name = sc.getString("name");
            JSONArray samplesArr = sc.getJSONArray("samples");

            List<CocoMapEvaluator.BoxEvalItem> boxItems = new ArrayList<>();
            List<CocoMapEvaluator.MaskEvalItem> maskItems = new ArrayList<>();

            for (int i = 0; i < samplesArr.length(); i++) {
                JSONObject smp = samplesArr.getJSONObject(i);
                String id = smp.getString("id");
                String deg = smp.getString("degradation");
                int w = smp.getInt("width");
                int h = smp.getInt("height");

                List<CocoMapEvaluator.GtBox> gtBoxes = new ArrayList<>();
                List<CocoMapEvaluator.GtMask> gtMasks = new ArrayList<>();
                JSONArray gtArr = smp.getJSONArray("gt");
                for (int g = 0; g < gtArr.length(); g++) {
                    JSONObject go = gtArr.getJSONObject(g);
                    int cid = go.getInt("class_id");
                    gtBoxes.add(new CocoMapEvaluator.GtBox(cid, parseBox(go.getJSONArray("box"))));
                    gtMasks.add(new CocoMapEvaluator.GtMask(cid, parseMaskRect(w, h, go.getJSONArray("mask_rect"))));
                }

                List<CocoMapEvaluator.PredBox> predBoxes = new ArrayList<>();
                List<CocoMapEvaluator.PredMask> predMasks = new ArrayList<>();
                JSONArray predArr = smp.getJSONArray("pred");
                for (int p = 0; p < predArr.length(); p++) {
                    JSONObject po = predArr.getJSONObject(p);
                    int cid = po.getInt("class_id");
                    float conf = (float) po.getDouble("confidence");
                    predBoxes.add(new CocoMapEvaluator.PredBox(cid, conf, parseBox(po.getJSONArray("box"))));
                    predMasks.add(new CocoMapEvaluator.PredMask(cid, conf, parseMaskRect(w, h, po.getJSONArray("mask_rect"))));
                }

                boxItems.add(new CocoMapEvaluator.BoxEvalItem(id, deg, gtBoxes, predBoxes, predBoxes));
                maskItems.add(new CocoMapEvaluator.MaskEvalItem(id, deg, gtMasks, predMasks, predMasks));
            }

            MapResult boxRes = CocoMapEvaluator.evaluateBoxes(boxItems, labels);
            MapResult maskRes = CocoMapEvaluator.evaluateMasks(maskItems, labels);

            JSONObject expBox = sc.getJSONObject("expected_box");
            JSONObject expMask = sc.getJSONObject("expected_mask");

            assertEquals("BOX mAP@0.5 mismatch in " + name,
                    (float) expBox.getDouble("map50"), boxRes.before.map50, 1e-4f);
            assertEquals("BOX mAP@0.5:0.95 mismatch in " + name,
                    (float) expBox.getDouble("map50_95"), boxRes.before.map50_95, 1e-4f);
            assertEquals("MASK mAP@0.5 mismatch in " + name,
                    (float) expMask.getDouble("map50"), maskRes.before.map50, 1e-4f);
            assertEquals("MASK mAP@0.5:0.95 mismatch in " + name,
                    (float) expMask.getDouble("map50_95"), maskRes.before.map50_95, 1e-4f);
        }
    }

    @Test
    public void reportsDegradationBreakdownAndHonestMapDecrease() {
        List<String> labels = Arrays.asList("person", "car");

        // Degradation 1 ("denoising"): after improves (0.0 -> 1.0)
        CocoMapEvaluator.BoxEvalItem s1 = new CocoMapEvaluator.BoxEvalItem(
                "s1",
                "denoising",
                Collections.singletonList(new CocoMapEvaluator.GtBox(0, new BoxF(0, 0, 20, 20))),
                Collections.emptyList(),
                Collections.singletonList(new CocoMapEvaluator.PredBox(0, 0.9f, new BoxF(0, 0, 20, 20))));

        // Degradation 2 ("dehazing"): after DECREASES (1.0 -> 0.0) — must be reported honestly!
        CocoMapEvaluator.BoxEvalItem s2 = new CocoMapEvaluator.BoxEvalItem(
                "s2",
                "dehazing",
                Collections.singletonList(new CocoMapEvaluator.GtBox(1, new BoxF(10, 10, 40, 40))),
                Collections.singletonList(new CocoMapEvaluator.PredBox(1, 0.9f, new BoxF(10, 10, 40, 40))),
                Collections.emptyList());

        MapResult res = CocoMapEvaluator.evaluateBoxes(Arrays.asList(s1, s2), labels);
        assertEquals(MapKind.BOX, res.kind);
        assertEquals(2, res.sampleCount);
        assertEquals(0.5f, res.before.map50, 1e-4f);
        assertEquals(0.5f, res.after.map50, 1e-4f);

        assertEquals(2, res.perDegradation.size());
        assertEquals("denoising", res.perDegradation.get(0).degradation);
        assertEquals(0.0f, res.perDegradation.get(0).before.map50, 1e-4f);
        assertEquals(1.0f, res.perDegradation.get(0).after.map50, 1e-4f);

        assertEquals("dehazing", res.perDegradation.get(1).degradation);
        assertEquals(1.0f, res.perDegradation.get(1).before.map50, 1e-4f);
        assertEquals(0.0f, res.perDegradation.get(1).after.map50, 1e-4f);
    }

    private static BoxF parseBox(JSONArray arr) throws Exception {
        return new BoxF(
                (float) arr.getDouble(0),
                (float) arr.getDouble(1),
                (float) arr.getDouble(2),
                (float) arr.getDouble(3));
    }

    private static BinaryMask parseMaskRect(int w, int h, JSONArray arr) throws Exception {
        return BinaryMask.fromRect(w, h, arr.getInt(0), arr.getInt(1), arr.getInt(2), arr.getInt(3));
    }

    private static String readResource(String path) throws Exception {
        InputStream in = CocoMapEvaluatorTest.class.getResourceAsStream(path);
        assertNotNull("Missing test resource: " + path + " (run tools/yolo/verify_map_evaluator.py)", in);
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
