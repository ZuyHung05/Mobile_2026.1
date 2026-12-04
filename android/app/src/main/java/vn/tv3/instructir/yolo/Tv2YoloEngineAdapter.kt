package vn.tv3.instructir.yolo

import android.content.Context
import android.graphics.Bitmap
import vn.tv2.yolo.GroundTruthBox as Tv2GroundTruthBox
import vn.tv2.yolo.GroundTruthMask as Tv2GroundTruthMask
import vn.tv2.yolo.MapKind as Tv2MapKind
import vn.tv2.yolo.MapResult as Tv2MapResult
import vn.tv2.yolo.Sample as Tv2Sample
import vn.tv2.yolo.YoloEngine as Tv2YoloEngine
import vn.tv3.instructir.yolo.contract.ClassMapResult
import vn.tv3.instructir.yolo.contract.DegradationMapResult
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.MapKind
import vn.tv3.instructir.yolo.contract.MapMetrics
import vn.tv3.instructir.yolo.contract.MapResult
import vn.tv3.instructir.yolo.contract.Sample
import vn.tv3.instructir.yolo.contract.Segmentation
import vn.tv3.instructir.yolo.contract.YoloEngine

/**
 * Adapter nối thẳng [vn.tv2.yolo.YoloEngine] (`:yolo-engine`) vào hợp đồng
 * [vn.tv3.instructir.yolo.contract.YoloEngine] của app TV3.
 */
class Tv2YoloEngineAdapter(context: Context) : YoloEngine {

    private val delegate = Tv2YoloEngine(context.applicationContext)

    override fun detect(bitmap: Bitmap): List<Detection> =
        delegate.detect(bitmap).map { d ->
            Detection(
                box = d.box,
                classId = d.classId,
                label = d.label,
                confidence = d.confidence,
            )
        }

    override fun segment(bitmap: Bitmap): List<Segmentation> =
        delegate.segment(bitmap).map { s ->
            Segmentation(
                box = s.box,
                classId = s.classId,
                label = s.label,
                confidence = s.confidence,
                mask = s.mask,
            )
        }

    override fun evaluateDetection(samples: List<Sample>): MapResult =
        delegate.evaluateDetection(samples.map(::toTv2Sample)).toContract()

    override fun evaluateSegmentation(samples: List<Sample>): MapResult =
        delegate.evaluateSegmentation(samples.map(::toTv2Sample)).toContract()

    override fun close() {
        delegate.close()
    }

    private fun toTv2Sample(sample: Sample): Tv2Sample = Tv2Sample(
        sample.id,
        sample.before,
        sample.after,
        sample.groundTruthBoxes.map { Tv2GroundTruthBox(it.classId, it.box) },
        sample.groundTruthMasks.map { Tv2GroundTruthMask(it.classId, it.mask) },
    )
}

internal fun Tv2MapResult.toContract(): MapResult = MapResult(
    kind = if (kind == Tv2MapKind.BOX) MapKind.BOX else MapKind.MASK,
    before = MapMetrics(before.map50, before.map50_95),
    after = MapMetrics(after.map50, after.map50_95),
    sampleCount = sampleCount,
    perClass = perClass.map { c ->
        ClassMapResult(
            classId = c.classId,
            label = c.label,
            before = MapMetrics(c.before.map50, c.before.map50_95),
            after = MapMetrics(c.after.map50, c.after.map50_95),
            groundTruthInstances = c.groundTruthInstances,
        )
    },
    perDegradation = perDegradation.map { d ->
        DegradationMapResult(
            degradation = d.degradation,
            sampleCount = d.sampleCount,
            before = MapMetrics(d.before.map50, d.before.map50_95),
            after = MapMetrics(d.after.map50, d.after.map50_95),
        )
    },
)
