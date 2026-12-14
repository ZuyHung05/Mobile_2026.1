package vn.tv3.instructir.yolo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import vn.tv1.restoration.RestorationEngine
import vn.tv2.yolo.BinaryMask
import vn.tv2.yolo.BoxF
import vn.tv2.yolo.CocoMapEvaluator
import vn.tv2.yolo.EvalManifestLoader
import vn.tv2.yolo.YoloEngine as Tv2YoloEngine
import vn.tv3.instructir.yolo.contract.MapResult

data class EvaluationProgress(
    val completed: Int,
    val total: Int,
    val currentSampleId: String,
    val currentDegradation: String,
)

data class EvaluationOutcome(
    val boxMap: MapResult,
    val maskMap: MapResult,
    val sampleCount: Int,
    val requestedBackend: RestorationEngine.Backend,
    val actualBackend: RestorationEngine.Backend,
    val fallbackReason: String?,
    val elapsedMs: Long,
)

/**
 * Hợp đồng chạy luồng đánh giá mAP đầy đủ:
 * nạp dataset có nhãn -> chạy RestorationEngine thật tạo ảnh sau -> chạy YoloEngine thật
 * tính Box mAP & Mask mAP tách biệt.
 */
interface EvaluationExecutor {
    suspend fun evaluate(
        backend: RestorationEngine.Backend,
        onProgress: (EvaluationProgress) -> Unit,
    ): Result<EvaluationOutcome>
}

/**
 * Orchestrator thực chạy hoàn toàn trên Android:
 * - Đọc `assets/yolo_eval_dataset/manifest.json` (tập 15 ảnh COCO val2017 có GT thật do TV2 chuẩn bị).
 * - Khởi tạo 1 [RestorationEngine] (TV1) và 1 [vn.tv2.yolo.YoloEngine] (TV2) trong cùng một khối
 *   worker không suspend để đảm bảo tuyệt đối thread affinity của cả hai engine.
 * - Xử lý **từng mẫu một** và giải phóng Bitmap tạm ngay sau khi trích xuất [BoxF] / [BinaryMask]
 *   để tránh OOM trên điện thoại thật.
 */
class AssetDatasetEvaluationRunner(
    private val context: Context,
    private val assetRoot: String = DEFAULT_ASSET_ROOT,
) : EvaluationExecutor {

    private val appContext = context.applicationContext

    override suspend fun evaluate(
        backend: RestorationEngine.Backend,
        onProgress: (EvaluationProgress) -> Unit,
    ): Result<EvaluationOutcome> = withContext(Dispatchers.Default) {
        val startedNs = System.nanoTime()
        var restorationEngine: RestorationEngine? = null
        var yoloEngine: Tv2YoloEngine? = null

        try {
            val manifestText = readAssetUtf8("$assetRoot/manifest.json")
            val manifest = EvalManifestLoader.parseManifest(manifestText)
            if (manifest.samples.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Tập đánh giá rỗng trong assets/$assetRoot/manifest.json."),
                )
            }

            ensureActive()
            restorationEngine = RestorationEngine(appContext, backend)
            yoloEngine = Tv2YoloEngine(appContext)
            ensureActive()

            val boxItems = ArrayList<CocoMapEvaluator.BoxEvalItem>(manifest.samples.size)
            val maskItems = ArrayList<CocoMapEvaluator.MaskEvalItem>(manifest.samples.size)
            var observedBackend: RestorationEngine.Backend = backend
            var observedFallback: String? = null

            for ((index, entry) in manifest.samples.withIndex()) {
                ensureActive()
                onProgress(
                    EvaluationProgress(
                        completed = index,
                        total = manifest.samples.size,
                        currentSampleId = entry.id,
                        currentDegradation = entry.degradation,
                    ),
                )

                val task = mapDegradationToTask(entry.degradation)
                val beforeBitmap = decodeAssetArgb("$assetRoot/${entry.beforePath}")
                var afterBitmap: Bitmap? = null
                try {
                    val restored = restorationEngine.restore(beforeBitmap, task)
                    observedBackend = restored.backend
                    if (!restored.fallbackReason.isNullOrBlank()) {
                        observedFallback = restored.fallbackReason
                    }
                    afterBitmap = restored.bitmap
                        ?: throw IllegalStateException("RestorationEngine trả về ảnh null cho mẫu ${entry.id}.")

                    ensureActive()

                    // 1. Box predictions (before & after)
                    val beforeDets = yoloEngine.detect(beforeBitmap).map { d ->
                        CocoMapEvaluator.PredBox(
                            d.classId,
                            d.confidence,
                            BoxF(d.box.left, d.box.top, d.box.right, d.box.bottom),
                        )
                    }
                    val afterDets = yoloEngine.detect(afterBitmap).map { d ->
                        CocoMapEvaluator.PredBox(
                            d.classId,
                            d.confidence,
                            BoxF(d.box.left, d.box.top, d.box.right, d.box.bottom),
                        )
                    }
                    val gtBoxes = entry.boxes.map { b -> CocoMapEvaluator.GtBox(b.classId, b.box) }
                    boxItems.add(
                        CocoMapEvaluator.BoxEvalItem(
                            entry.id,
                            entry.degradation,
                            gtBoxes,
                            beforeDets,
                            afterDets,
                        ),
                    )

                    ensureActive()

                    // 2. Mask predictions (before & after) — extract BinaryMask and recycle Bitmaps immediately
                    val beforeSegs = extractPredMasksAndRecycle(yoloEngine.segment(beforeBitmap))
                    val afterSegs = extractPredMasksAndRecycle(yoloEngine.segment(afterBitmap))
                    val gtMasks = entry.masks.map { m ->
                        val maskBmp = decodeAssetArgb("$assetRoot/${m.maskPath}")
                        try {
                            CocoMapEvaluator.GtMask(m.classId, bitmapAlphaToBinaryMask(maskBmp))
                        } finally {
                            maskBmp.recycle()
                        }
                    }
                    maskItems.add(
                        CocoMapEvaluator.MaskEvalItem(
                            entry.id,
                            entry.degradation,
                            gtMasks,
                            beforeSegs,
                            afterSegs,
                        ),
                    )
                } finally {
                    beforeBitmap.recycle()
                    afterBitmap?.recycle()
                }
            }

            ensureActive()
            onProgress(
                EvaluationProgress(
                    completed = manifest.samples.size,
                    total = manifest.samples.size,
                    currentSampleId = "Hoàn tất tính mAP…",
                    currentDegradation = "overall",
                ),
            )

            val labels = yoloEngine.labels
            val boxMap = CocoMapEvaluator.evaluateBoxes(boxItems, labels).toContract()
            val maskMap = CocoMapEvaluator.evaluateMasks(maskItems, labels).toContract()
            val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L

            Result.success(
                EvaluationOutcome(
                    boxMap = boxMap,
                    maskMap = maskMap,
                    sampleCount = manifest.samples.size,
                    requestedBackend = backend,
                    actualBackend = observedBackend,
                    fallbackReason = observedFallback,
                    elapsedMs = elapsedMs,
                ),
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            Result.failure(error)
        } catch (error: OutOfMemoryError) {
            Result.failure(IllegalStateException("Hết bộ nhớ trong quá trình đánh giá mAP.", error))
        } finally {
            try {
                yoloEngine?.close()
            } catch (_: Throwable) {
            }
            try {
                restorationEngine?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun extractPredMasksAndRecycle(
        segs: List<vn.tv2.yolo.Segmentation>,
    ): List<CocoMapEvaluator.PredMask> = segs.map { seg ->
        try {
            CocoMapEvaluator.PredMask(seg.classId, seg.confidence, bitmapAlphaToBinaryMask(seg.mask))
        } finally {
            seg.mask.recycle()
        }
    }

    private fun bitmapAlphaToBinaryMask(bitmap: Bitmap): BinaryMask {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return BinaryMask.fromArgbAlpha(pixels, w, h)
    }

    private fun decodeAssetArgb(path: String): Bitmap {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return appContext.assets.open(path).use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
                ?: throw IOException("Không giải mã được ảnh đánh giá: $path")
        }
    }

    private fun readAssetUtf8(path: String): String {
        return try {
            appContext.assets.open(path).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    out.write(buf, 0, n)
                }
                String(out.toByteArray(), StandardCharsets.UTF_8)
            }
        } catch (e: IOException) {
            throw IOException(
                "Không tìm thấy tập đánh giá tại assets/$path. Chạy tools/yolo/prepare_eval_dataset.py rồi build lại APK.",
                e,
            )
        }
    }

    companion object {
        const val DEFAULT_ASSET_ROOT = "yolo_eval_dataset"

        internal fun mapDegradationToTask(degradation: String): RestorationEngine.Task =
            when (degradation.trim().lowercase(Locale.US)) {
                "denoising" -> RestorationEngine.Task.DENOISING
                "deraining" -> RestorationEngine.Task.DERAINING
                "dehazing" -> RestorationEngine.Task.DEHAZING
                "deblurring" -> RestorationEngine.Task.DEBLURRING
                "low_light", "low-light", "lowlight" -> RestorationEngine.Task.LOW_LIGHT
                else -> RestorationEngine.Task.DENOISING
            }
    }
}
