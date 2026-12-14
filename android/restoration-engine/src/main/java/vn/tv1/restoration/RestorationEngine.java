package vn.tv1.restoration;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.gpu.CompatibilityList;
import org.tensorflow.lite.gpu.GpuDelegate;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Create, call and close on the same worker thread. Not safe for concurrent use. */
public final class RestorationEngine implements AutoCloseable {
    public enum Task {
        DENOISING("denoising"), DERAINING("deraining"), DEHAZING("dehazing"),
        DEBLURRING("deblurring"), LOW_LIGHT("low_light");
        final String asset;
        Task(String asset) { this.asset = asset; }
    }
    /**
     * CPU, GPU or AUTO (try GPU, fall back to CPU).
     *
     * <p>There is deliberately no HYBRID value: LiteRT 1.4.2's Java GPU delegate can neither force
     * nor limit graph partitions ({@code GpuDelegateFactory.Options} exposes no max-partitions
     * setting). The engine's native probe measures the actual partition instead; callers classify
     * a run from {@link Result#partitionKnown}/{@link Result#fullGpu} and the exact op counts,
     * which stay UNKNOWN when the probe cannot measure.
     */
    public enum Backend { CPU, GPU, AUTO }
    public static final class Result {
        public final Bitmap bitmap;
        /**
         * GPU means a delegate was requested successfully. The partition fields below then carry
         * verified counts when the native probe succeeded, or stay UNKNOWN otherwise.
         */
        public final Backend backend;
        public final String fallbackReason;

        /**
         * Whether the partition fields below carry verified information for this result.
         *
         * <p>True for {@link Backend#CPU} results, including AUTO runs that fell back to CPU: the
         * whole graph ran on CPU, so zero graph ops ran on the GPU delegate. {@link #totalOpCount}
         * stays -1 because the total is not needed for CPU-only reporting. For
         * {@link Backend#GPU} results this is true only when the native probe obtained the exact
         * delegated-node count from LiteRT telemetry; if the probe could not run (for example the
         * GPU delegate failed to initialize) the result stays UNKNOWN rather than guessed.
         */
        public final boolean partitionKnown;

        /**
         * True only when every graph op is verified to run on the GPU delegate.
         *
         * <p>This is {@code gpuOpCount == totalOpCount} from the native probe. It is false for CPU
         * results and for GPU results whose partition is unknown.
         */
        public final boolean fullGpu;

        /** Graph ops delegated to GPU: 0 for CPU results, -1 when unknown. */
        public final int gpuOpCount;

        /**
         * Total graph op count: -1 when unknown. CPU results leave it unknown because the total is
         * irrelevant for CPU-only reporting; GPU results fill it from the verified probe.
         */
        public final int totalOpCount;

        /**
         * {@code gpuOpCount / totalOpCount * 100}: 0 for CPU results, -1 when unknown.
         */
        public final float gpuPercentage;

        Result(Bitmap bitmap, Backend backend, String fallbackReason, boolean partitionKnown,
               boolean fullGpu, int gpuOpCount, int totalOpCount, float gpuPercentage) {
            this.bitmap = bitmap;
            this.backend = backend;
            this.fallbackReason = fallbackReason;
            this.partitionKnown = partitionKnown;
            this.fullGpu = fullGpu;
            this.gpuOpCount = gpuOpCount;
            this.totalOpCount = totalOpCount;
            this.gpuPercentage = gpuPercentage;
        }

        /** A CPU run (explicit or AUTO fallback) executes the whole graph on CPU; GPU coverage is known to be 0. */
        static Result cpu(Bitmap bitmap, String fallbackReason) {
            return new Result(bitmap, Backend.CPU, fallbackReason, true, false, 0, -1, 0f);
        }

        /**
         * A GPU run whose partition was measured by {@link GpuPartitionProbe}.
         *
         * <p>Missing or inconsistent probe data keeps the result UNKNOWN; verified data fills the
         * partition fields exactly as measured.
         */
        static Result gpu(Bitmap bitmap, GpuPartitionProbe.PartitionInfo partition) {
            if (partition == null || !partition.known) {
                return new Result(bitmap, Backend.GPU, null, false, false, -1, -1, -1f);
            }
            int gpuOps = partition.gpuOpCount;
            int totalOps = partition.totalOpCount;
            if (totalOps <= 0 || gpuOps < 0 || gpuOps > totalOps) {
                return new Result(bitmap, Backend.GPU, null, false, false, -1, -1, -1f);
            }
            return new Result(bitmap, Backend.GPU, null, true, gpuOps == totalOps, gpuOps, totalOps,
                    100f * gpuOps / totalOps);
        }

        /** A GPU run whose partition could not be measured. */
        static Result gpu(Bitmap bitmap) {
            return gpu(bitmap, null);
        }
    }

    /**
     * Process-wide caching for the native partition probe. The probe creates a temporary GPU
     * context, so it must run once per model/options pair and never concurrently with another
     * probe. The lock also covers the cache write, which keeps the first engine construction on
     * each thread serialized with respect to the others.
     */
    private static final Object PROBE_CACHE_LOCK = new Object();
    private static String probeCacheKey;
    private static GpuPartitionProbe.PartitionInfo probeCache;

    private final Context context;
    private final Thread owner;
    private final Backend requested;
    private final ByteBuffer model;
    private Interpreter interpreter;
    private GpuDelegate gpuDelegate;
    private Backend backend;
    private String fallbackReason;
    private GpuPartitionProbe.PartitionInfo partitionInfo;
    private int imageIndex;
    private int embeddingIndex;
    private boolean closed;
    private boolean triedOpenGl;

    private static final class InvalidModelOutput extends IllegalStateException {
        InvalidModelOutput() { super("Non-finite model output"); }
    }

    public RestorationEngine(Context context, Backend requested) throws IOException {
        if (context == null || requested == null) throw new IllegalArgumentException("Context and backend are required");
        this.context = context.getApplicationContext();
        this.owner = Thread.currentThread();
        this.requested = requested;
        this.model = mapModel();
        if (requested == Backend.CPU) {
            try {
                initialize(false);
            } catch (RuntimeException | LinkageError error) {
                releaseRuntime();
                throw error;
            }
        } else {
            try {
                initialize(true);
            } catch (RuntimeException | LinkageError error) {
                releaseRuntime();
                if (requested == Backend.GPU) throw new IllegalStateException("GPU initialization failed", error);
                fallbackReason = "GPU initialization failed: " + error;
                try {
                    initialize(false);
                } catch (RuntimeException | LinkageError cpuError) {
                    releaseRuntime();
                    throw cpuError;
                }
            }
        }
    }

    private void initialize(boolean gpu) {
        Interpreter.Options options = new Interpreter.Options().setNumThreads(4);
        partitionInfo = null;
        if (gpu) {
            try (CompatibilityList compatibility = new CompatibilityList()) {
                if (!compatibility.isDelegateSupportedOnThisDevice()) {
                    throw new IllegalStateException("GPU delegate reports device unsupported");
                }
                GpuDelegate.Options gpuOptions = compatibility.getBestOptionsForThisDevice();
                gpuOptions.setPrecisionLossAllowed(false);
                if (triedOpenGl) {
                    // The default delegate probe does not describe a forced OpenGL retry.
                    gpuOptions.setForceBackend(GpuDelegate.Options.GpuBackend.OPENGL);
                } else {
                    partitionInfo = probeGpuPartition();
                }
                gpuDelegate = new GpuDelegate(gpuOptions);
                options.addDelegate(gpuDelegate);
            }
        }
        model.rewind();
        interpreter = new Interpreter(model, options);
        interpreter.allocateTensors();
        if (interpreter.getInputTensorCount() != 2 || interpreter.getOutputTensorCount() != 1) {
            throw new IllegalArgumentException("Unexpected model tensor count");
        }
        imageIndex = -1;
        embeddingIndex = -1;
        for (int i = 0; i < 2; i++) {
            int[] shape = interpreter.getInputTensor(i).shape();
            if (interpreter.getInputTensor(i).dataType() != DataType.FLOAT32) throw new IllegalArgumentException("Input must be FP32");
            if (Arrays.equals(shape, new int[]{1, 256, 256, 3})) imageIndex = i;
            if (Arrays.equals(shape, new int[]{1, 256})) embeddingIndex = i;
        }
        if (imageIndex < 0 || embeddingIndex < 0 || interpreter.getOutputTensor(0).dataType() != DataType.FLOAT32 ||
                !Arrays.equals(interpreter.getOutputTensor(0).shape(), new int[]{1, 256, 256, 3})) {
            throw new IllegalArgumentException("Unexpected model input or output shape");
        }
        backend = gpu ? Backend.GPU : Backend.CPU;
    }

    /**
     * Runs the native probe once per model/options pair and returns the cached result.
     *
     * <p>The probe resolves the LiteRT C API with dlopen and creates a GPU delegate with
     * {@code TfLiteGpuDelegateV2Create(nullptr)}, i.e. {@code TfLiteGpuDelegateOptionsV2Default()}
     * (max_delegated_partitions=1, quantized models allowed, is_precision_loss_allowed=true,
     * FAST_SINGLE_ANSWER). The Java options above resolve to the same effective configuration: the
     * Java-to-native bridge never writes is_precision_loss_allowed, so it keeps the default true;
     * {@code setPrecisionLossAllowed(false)} only means the bridge does not override the inference
     * preference to MIN_LATENCY/MIN_MEMORY_USAGE. Maintenance warning: if the engine ever calls
     * {@code setPrecisionLossAllowed(true)}, the bridge starts overriding the priority and this
     * probe must be updated to match.
     */
    private GpuPartitionProbe.PartitionInfo probeGpuPartition() {
        String key = "instructir/instructir-7d-fp32.tflite:" + model.capacity() +
                ":TfLiteGpuDelegateV2Default";
        synchronized (PROBE_CACHE_LOCK) {
            if (key.equals(probeCacheKey)) return probeCache;
            GpuPartitionProbe.PartitionInfo info = GpuPartitionProbe.probe(model);
            probeCacheKey = key;
            probeCache = info;
            return info;
        }
    }

    public Result restore(Bitmap bitmap, Task task) throws IOException {
        return restore(bitmap, task, () -> {});
    }

    /** The checkpoint may throw CancellationException to stop between inference calls. */
    public Result restore(Bitmap bitmap, Task task, Runnable checkpoint) throws IOException {
        checkThread();
        if (bitmap == null || task == null || bitmap.isRecycled()) throw new IllegalArgumentException("Valid bitmap and task required");
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        int[] pixels = new int[Math.multiplyExact(width, height)];
        Bitmap readable = bitmap;
        if (bitmap.getConfig() == Bitmap.Config.HARDWARE) {
            readable = bitmap.copy(Bitmap.Config.ARGB_8888, false);
            if (readable == null) throw new IllegalStateException("Cannot copy hardware bitmap to CPU memory");
        }
        try {
            readable.getPixels(pixels, 0, width, 0, 0, width, height);
        } finally {
            if (readable != bitmap) readable.recycle();
        }
        float[] rgb = new float[Math.multiplyExact(pixels.length, 3)];
        for (int i = 0; i < pixels.length; i++) {
            rgb[i * 3] = ((pixels[i] >>> 16) & 255) / 255f;
            rgb[i * 3 + 1] = ((pixels[i] >>> 8) & 255) / 255f;
            rgb[i * 3 + 2] = (pixels[i] & 255) / 255f;
        }
        float[] restored = restoreFloat(rgb, width, height, task, checkpoint);
        checkpoint.run();
        for (int i = 0; i < pixels.length; i++) {
            int red = quantize(restored[i * 3]);
            int green = quantize(restored[i * 3 + 1]);
            int blue = quantize(restored[i * 3 + 2]);
            pixels[i] = 0xff000000 | (red << 16) | (green << 8) | blue;
        }
        Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        result.setPixels(pixels, 0, width, 0, 0, width, height);
        return backend == Backend.CPU ? Result.cpu(result, fallbackReason)
                : Result.gpu(result, partitionInfo);
    }

    float[] restoreFloat(float[] rgb, int width, int height, Task task) throws IOException {
        return restoreFloat(rgb, width, height, task, () -> {});
    }

    private float[] restoreFloat(float[] rgb, int width, int height, Task task, Runnable checkpoint) throws IOException {
        checkThread();
        byte[] embedding = readAsset("instructir/" + task.asset + ".bin");
        if (embedding.length != 256 * Float.BYTES) throw new IOException("Invalid embedding length");
        ByteBuffer values = ByteBuffer.wrap(embedding).order(ByteOrder.LITTLE_ENDIAN);
        while (values.hasRemaining()) {
            if (!Float.isFinite(values.getFloat())) throw new IOException("Embedding contains a non-finite value");
        }
        try {
            return process(rgb, width, height, embedding, checkpoint);
        } catch (RuntimeException error) {
            if (error instanceof java.util.concurrent.CancellationException || backend != Backend.GPU) throw error;
            Throwable gpuError = error;
            if (error instanceof InvalidModelOutput && !triedOpenGl) {
                checkpoint.run();
                releaseRuntime();
                triedOpenGl = true;
                try {
                    initialize(true);
                    return process(rgb, width, height, embedding, checkpoint);
                } catch (RuntimeException | LinkageError retryError) {
                    if (retryError instanceof java.util.concurrent.CancellationException) throw retryError;
                    retryError.addSuppressed(error);
                    gpuError = retryError;
                    if (requested == Backend.GPU) {
                        releaseRuntime();
                        closed = true;
                        throw retryError;
                    }
                }
            }
            if (requested != Backend.AUTO) throw error;
            releaseRuntime();
            fallbackReason = "GPU inference failed: " + gpuError;
            try {
                initialize(false);
            } catch (RuntimeException | LinkageError cpuError) {
                releaseRuntime();
                closed = true;
                throw cpuError;
            }
            return process(rgb, width, height, embedding, checkpoint);
        }
    }

    private float[] process(float[] rgb, int width, int height, byte[] embeddingBytes, Runnable checkpoint) {
        ByteBuffer imageBuffer = ByteBuffer.allocateDirect(256 * 256 * 3 * Float.BYTES).order(ByteOrder.nativeOrder());
        ByteBuffer embeddingBuffer = ByteBuffer.allocateDirect(256 * Float.BYTES).order(ByteOrder.nativeOrder());
        ByteBuffer rawEmbedding = ByteBuffer.wrap(embeddingBytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 256; i++) embeddingBuffer.putFloat(rawEmbedding.getFloat());
        ByteBuffer outputBuffer = ByteBuffer.allocateDirect(256 * 256 * 3 * Float.BYTES).order(ByteOrder.nativeOrder());
        return PatchProcessor.restore(rgb, width, height, (input, output) -> {
            checkpoint.run();
            imageBuffer.rewind();
            for (float value : input) imageBuffer.putFloat(value);
            imageBuffer.rewind();
            embeddingBuffer.rewind();
            outputBuffer.rewind();
            Object[] inputs = new Object[2];
            inputs[imageIndex] = imageBuffer;
            inputs[embeddingIndex] = embeddingBuffer;
            Map<Integer, Object> outputs = new HashMap<>();
            outputs.put(0, outputBuffer);
            interpreter.runForMultipleInputsOutputs(inputs, outputs);
            outputBuffer.rewind();
            for (int i = 0; i < output.length; i++) {
                output[i] = outputBuffer.getFloat();
                if (!Float.isFinite(output[i])) throw new InvalidModelOutput();
            }
        });
    }

    private static int quantize(float value) {
        // NumPy rint uses round-to-even, including halfway values.
        return (int) Math.rint(Math.max(0f, Math.min(1f, value)) * 255f);
    }

    private byte[] readAsset(String path) throws IOException {
        try (InputStream input = context.getAssets().open(path); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toByteArray();
        }
    }

    private ByteBuffer mapModel() throws IOException {
        try {
            AssetFileDescriptor descriptor = context.getAssets().openFd("instructir/instructir-7d-fp32.tflite");
            try (FileInputStream input = descriptor.createInputStream()) {
                return input.getChannel().map(FileChannel.MapMode.READ_ONLY,
                        descriptor.getStartOffset(), descriptor.getDeclaredLength()).order(ByteOrder.nativeOrder());
            } finally {
                descriptor.close();
            }
        } catch (IOException error) {
            throw new IOException("Cannot map model asset. Ensure the app packages .tflite files uncompressed.", error);
        }
    }

    private void checkThread() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Engine must be used on its creation thread");
        if (closed) throw new IllegalStateException("Engine is closed");
    }
    private void releaseRuntime() {
        if (interpreter != null) { interpreter.close(); interpreter = null; }
        if (gpuDelegate != null) { gpuDelegate.close(); gpuDelegate = null; }
    }
    @Override public void close() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Close on the creation thread");
        if (!closed) { releaseRuntime(); closed = true; }
    }
}

/**
 * Native probe that measures the exact GPU graph partition of the restoration model.
 *
 * <p>It resolves LiteRT's exported C API at runtime ({@code libtensorflowlite_jni.so} and
 * {@code libtensorflowlite_gpu_jni.so}), creates a GPU delegate with the same configuration as
 * {@link RestorationEngine}'s Java delegate, and reads the number of nodes delegated from the
 * {@code GpuDelegate::DelegatePrepare} telemetry setting. The runtime error reporter is used as a
 * cross-check when the delegate reports unsupported ops. Every failure path returns UNKNOWN; the
 * probe never guesses and never crashes when the native libraries or symbols are unavailable.
 *
 * <p>ABI note: {@code libgpu_partition_probe.so} is only packaged for {@code arm64-v8a} and
 * {@code x86_64}. On any other ABI {@code System.loadLibrary} fails and the probe fails closed to
 * UNKNOWN, so the official benchmark device should be arm64.
 *
 * <p>This class is declared in RestorationEngine.java, as a package-private top-level class, so
 * that the host JVM harness (android/tests/run_host_engine_test.sh), which compiles only
 * RestorationEngine.java and PatchProcessor.java, can resolve it. Its binary name is still
 * {@code vn.tv1.restoration.GpuPartitionProbe}.
 */
final class GpuPartitionProbe {
    /** Status values returned by nativeProbe; keep in sync with gpu_partition_probe.cpp. */
    private static final int STATUS_TELEMETRY = 0;
    private static final int STATUS_TELEMETRY_REPORTER = 1;
    private static final int STATUS_LIBRARY_LOAD_FAILED = 2;
    private static final int STATUS_SYMBOL_MISSING = 3;
    private static final int STATUS_MODEL_CREATE_FAILED = 4;
    private static final int STATUS_GPU_DELEGATE_CREATE_FAILED = 5;
    private static final int STATUS_INTERPRETER_CREATE_FAILED = 6;
    private static final int STATUS_TELEMETRY_MISSING = 7;
    private static final int STATUS_INCONSISTENT_COUNTS = 8;
    private static final int STATUS_BAD_MODEL_BUFFER = 9;
    private static final int STATUS_INTERNAL_ERROR = 10;

    // Read only Model.subgraphs[0].operators from the bundled TFL3 asset, as in count_tflite_ops.py.
    static int operatorCount(ByteBuffer model) {
        ByteBuffer data = model.slice().order(ByteOrder.LITTLE_ENDIAN);
        try {
            if (data.getInt(4) != 0x334c4654) return -1; // TFL3
            int graphs = vector(data, data.getInt(0), 2);
            if (data.getInt(graphs) != 1) return -1;
            int first = Math.addExact(graphs, 4);
            int graph = Math.addExact(first, data.getInt(first));
            int operators = vector(data, graph, 3);
            int count = data.getInt(operators);
            return count > 0 && count <= (data.limit() - operators - 4) / 4 ? count : -1;
        } catch (IndexOutOfBoundsException | ArithmeticException error) {
            return -1;
        }
    }

    private static int vector(ByteBuffer data, int table, int field) {
        int vtable = Math.subtractExact(table, data.getInt(table));
        int slot = 4 + 2 * field;
        if (Short.toUnsignedInt(data.getShort(vtable)) < slot + 2) throw new IndexOutOfBoundsException();
        int offset = Short.toUnsignedInt(data.getShort(Math.addExact(vtable, slot)));
        if (offset == 0) throw new IndexOutOfBoundsException();
        int address = Math.addExact(table, offset);
        return Math.addExact(address, data.getInt(address));
    }

    private static final boolean NATIVE_AVAILABLE;

    static {
        boolean available;
        try {
            System.loadLibrary("gpu_partition_probe");
            available = true;
        } catch (Throwable error) {
            // Host JVM tests and ABI-filtered devices do not package the probe. The engine then
            // keeps reporting UNKNOWN, exactly as before the probe existed.
            available = false;
        }
        NATIVE_AVAILABLE = available;
    }

    /** Result of one probe. Immutable and safe to share between engines. */
    static final class PartitionInfo {
        final boolean known;
        final int gpuOpCount;
        final int totalOpCount;
        final boolean fullGpu;
        /** Source of the numbers, for example "telemetry+reporter", or "UNKNOWN:<reason>". */
        final String method;

        private PartitionInfo(boolean known, int gpuOpCount, int totalOpCount, boolean fullGpu,
                              String method) {
            this.known = known;
            this.gpuOpCount = gpuOpCount;
            this.totalOpCount = totalOpCount;
            this.fullGpu = fullGpu;
            this.method = method;
        }

        static PartitionInfo unknown(String method) {
            return new PartitionInfo(false, -1, -1, false, method);
        }

        static PartitionInfo verified(int gpuOpCount, int totalOpCount, String method) {
            if (totalOpCount <= 0 || gpuOpCount <= 0 || gpuOpCount > totalOpCount) {
                return unknown("UNKNOWN:inconsistent_counts");
            }
            return new PartitionInfo(true, gpuOpCount, totalOpCount, gpuOpCount == totalOpCount,
                    method);
        }
    }

    private GpuPartitionProbe() {}

    /**
     * Measures {@code model}. The buffer is the engine's mapped model and is not copied or
     * modified; the caller must keep it alive for the duration of the call.
     */
    static PartitionInfo probe(ByteBuffer model) {
        if (!NATIVE_AVAILABLE) return PartitionInfo.unknown("UNKNOWN:native_unavailable");
        if (model == null || !model.isDirect()) {
            return PartitionInfo.unknown("UNKNOWN:bad_model_buffer");
        }

        int expectedOps = operatorCount(model);
        if (expectedOps <= 0) return PartitionInfo.unknown("UNKNOWN:bad_model_buffer");
        final int[] raw;
        try {
            raw = nativeProbe(model, expectedOps);
        } catch (Throwable error) {
            return PartitionInfo.unknown("UNKNOWN:probe_error");
        }
        if (raw == null || raw.length != 7) return PartitionInfo.unknown("UNKNOWN:probe_error");

        final int status = raw[0];
        final int gpuOps = raw[1];
        final int totalOps = raw[2];
        final int reporterGpu = raw[3];
        final int reporterCpu = raw[4];
        final boolean telemetrySeen = raw[5] != 0;
        final boolean reporterSeen = raw[6] != 0;

        switch (status) {
            case STATUS_TELEMETRY:
            case STATUS_TELEMETRY_REPORTER:
                if (!telemetrySeen) return PartitionInfo.unknown("UNKNOWN:telemetry_missing");
                if (totalOps != expectedOps ||
                        (reporterSeen && (reporterGpu != gpuOps ||
                                (long) reporterGpu + reporterCpu != totalOps))) {
                    return PartitionInfo.unknown("UNKNOWN:inconsistent_counts");
                }
                return PartitionInfo.verified(gpuOps, totalOps,
                        status == STATUS_TELEMETRY_REPORTER ? "telemetry+reporter" : "telemetry");
            case STATUS_LIBRARY_LOAD_FAILED:
                return PartitionInfo.unknown("UNKNOWN:library_load_failed");
            case STATUS_SYMBOL_MISSING:
                return PartitionInfo.unknown("UNKNOWN:symbol_missing");
            case STATUS_MODEL_CREATE_FAILED:
                return PartitionInfo.unknown("UNKNOWN:model_create_failed");
            case STATUS_GPU_DELEGATE_CREATE_FAILED:
                return PartitionInfo.unknown("UNKNOWN:gpu_delegate_create_failed");
            case STATUS_INTERPRETER_CREATE_FAILED:
                return PartitionInfo.unknown("UNKNOWN:interpreter_create_failed");
            case STATUS_TELEMETRY_MISSING:
                return PartitionInfo.unknown("UNKNOWN:telemetry_missing");
            case STATUS_INCONSISTENT_COUNTS:
                return PartitionInfo.unknown("UNKNOWN:inconsistent_counts");
            case STATUS_BAD_MODEL_BUFFER:
                return PartitionInfo.unknown("UNKNOWN:bad_model_buffer");
            case STATUS_INTERNAL_ERROR:
                return PartitionInfo.unknown("UNKNOWN:internal_error");
            default:
                return PartitionInfo.unknown("UNKNOWN:native_status_" + status);
        }
    }

    /**
     * Returns {status, gpuOpCount, totalOpCount, reporterGpu, reporterCpu, telemetrySeen,
     * reporterSeen}. All values are integers so the native side needs no object allocation.
     */
    private static native int[] nativeProbe(ByteBuffer model, int expectedOps);
}
