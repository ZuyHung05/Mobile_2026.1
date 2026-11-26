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
    public enum Backend { CPU, GPU, AUTO }
    public static final class Result {
        public final Bitmap bitmap;
        /** GPU means a delegate was requested successfully. Graph partitioning needs device logs. */
        public final Backend backend;
        public final String fallbackReason;
        Result(Bitmap bitmap, Backend backend, String fallbackReason) {
            this.bitmap = bitmap;
            this.backend = backend;
            this.fallbackReason = fallbackReason;
        }
    }

    private final Context context;
    private final Thread owner;
    private final Backend requested;
    private final ByteBuffer model;
    private Interpreter interpreter;
    private GpuDelegate gpuDelegate;
    private Backend backend;
    private String fallbackReason;
    private int imageIndex;
    private int embeddingIndex;
    private boolean closed;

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
        if (gpu) {
            try (CompatibilityList compatibility = new CompatibilityList()) {
                if (!compatibility.isDelegateSupportedOnThisDevice()) {
                    throw new IllegalStateException("GPU delegate reports device unsupported");
                }
                GpuDelegate.Options gpuOptions = compatibility.getBestOptionsForThisDevice();
                gpuOptions.setPrecisionLossAllowed(false);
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

    public Result restore(Bitmap bitmap, Task task) throws IOException {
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
        float[] restored = restoreFloat(rgb, width, height, task);
        for (int i = 0; i < pixels.length; i++) {
            int red = quantize(restored[i * 3]);
            int green = quantize(restored[i * 3 + 1]);
            int blue = quantize(restored[i * 3 + 2]);
            pixels[i] = 0xff000000 | (red << 16) | (green << 8) | blue;
        }
        Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        result.setPixels(pixels, 0, width, 0, 0, width, height);
        return new Result(result, backend, fallbackReason);
    }

    float[] restoreFloat(float[] rgb, int width, int height, Task task) throws IOException {
        checkThread();
        byte[] embedding = readAsset("instructir/" + task.asset + ".bin");
        if (embedding.length != 256 * Float.BYTES) throw new IOException("Invalid embedding length");
        ByteBuffer values = ByteBuffer.wrap(embedding).order(ByteOrder.LITTLE_ENDIAN);
        while (values.hasRemaining()) {
            if (!Float.isFinite(values.getFloat())) throw new IOException("Embedding contains a non-finite value");
        }
        try {
            return process(rgb, width, height, embedding);
        } catch (RuntimeException error) {
            if (requested != Backend.AUTO || backend != Backend.GPU) throw error;
            releaseRuntime();
            fallbackReason = "GPU inference failed: " + error;
            try {
                initialize(false);
            } catch (RuntimeException | LinkageError cpuError) {
                releaseRuntime();
                closed = true;
                throw cpuError;
            }
            return process(rgb, width, height, embedding);
        }
    }

    private float[] process(float[] rgb, int width, int height, byte[] embeddingBytes) {
        ByteBuffer imageBuffer = ByteBuffer.allocateDirect(256 * 256 * 3 * Float.BYTES).order(ByteOrder.nativeOrder());
        ByteBuffer embeddingBuffer = ByteBuffer.allocateDirect(256 * Float.BYTES).order(ByteOrder.nativeOrder());
        ByteBuffer rawEmbedding = ByteBuffer.wrap(embeddingBytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 256; i++) embeddingBuffer.putFloat(rawEmbedding.getFloat());
        ByteBuffer outputBuffer = ByteBuffer.allocateDirect(256 * 256 * 3 * Float.BYTES).order(ByteOrder.nativeOrder());
        return PatchProcessor.restore(rgb, width, height, (input, output) -> {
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
                if (!Float.isFinite(output[i])) throw new IllegalStateException("Non-finite model output");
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
