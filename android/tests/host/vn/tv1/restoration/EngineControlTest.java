package vn.tv1.restoration;
import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import java.nio.file.*;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.gpu.CompatibilityList;

public final class EngineControlTest {
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("tv1-engine-host-");
        Path assets = Files.createDirectories(root.resolve("instructir"));
        Files.write(assets.resolve("instructir-7d-fp32.tflite"), new byte[128]);
        Files.write(assets.resolve("denoising.bin"), new byte[1024]);
        Context context = new Context(new AssetManager(root.toFile()));
        Bitmap input = Bitmap.createBitmap(257, 1, Bitmap.Config.ARGB_8888);
        input.eraseColor(0xff536781);
        CompatibilityList.supported = true;
        Interpreter.gpuCalls = Interpreter.cpuCalls = 0;
        Interpreter.failGpuOnSecondPatch = true;
        RestorationEngine engine = new RestorationEngine(context, RestorationEngine.Backend.AUTO);
        RestorationEngine.Result result = engine.restore(input, RestorationEngine.Task.DENOISING);
        require(result.backend == RestorationEngine.Backend.CPU, "AUTO did not switch to CPU");
        require(result.fallbackReason.contains("injected GPU failure"), "Failure reason missing");
        require(Interpreter.gpuCalls == 2 && Interpreter.cpuCalls == 2, "Full image was not retried on CPU");
        for (int x = 0; x < 257; x++) require(result.bitmap.getPixel(x, 0) == 0xff536781, "Partial GPU output leaked at " + x);
        engine.close();
        Interpreter.gpuCalls = Interpreter.cpuCalls = 0;
        try (RestorationEngine cancellable = new RestorationEngine(context, RestorationEngine.Backend.AUTO)) {
            try {
                cancellable.restore(input, RestorationEngine.Task.DENOISING, () -> {
                    if (Interpreter.gpuCalls == 1) throw new java.util.concurrent.CancellationException();
                });
                throw new AssertionError("Cancellation was ignored");
            } catch (java.util.concurrent.CancellationException expected) {
                require(Interpreter.gpuCalls == 1 && Interpreter.cpuCalls == 0,
                        "Cancellation ran another patch or fell back to CPU");
            }
        }
        try { engine.restore(input, RestorationEngine.Task.DENOISING); throw new AssertionError("Closed engine accepted work"); }
        catch (IllegalStateException expected) {}
        CompatibilityList.supported = false;
        Interpreter.failGpuOnSecondPatch = false;
        Interpreter.cpuCalls = 0;
        try (RestorationEngine fallback = new RestorationEngine(context, RestorationEngine.Backend.AUTO)) {
            RestorationEngine.Result cpu = fallback.restore(input, RestorationEngine.Task.DENOISING);
            require(cpu.backend == RestorationEngine.Backend.CPU && cpu.fallbackReason != null, "Unsupported GPU fallback failed");
            Bitmap hardware = Bitmap.createBitmap(1, 1, Bitmap.Config.HARDWARE);
            hardware.eraseColor(0xff536781);
            require(fallback.restore(hardware, RestorationEngine.Task.DENOISING).bitmap.getPixel(0, 0) == 0xff536781,
                    "Hardware bitmap was not copied for reading");
            require(!hardware.isRecycled(), "The caller's hardware bitmap was recycled");
            Throwable[] crossThread = new Throwable[1];
            Thread other = new Thread(() -> {
                try { fallback.restore(input, RestorationEngine.Task.DENOISING); }
                catch (Throwable error) { crossThread[0] = error; }
            });
            other.start();
            other.join();
            require(crossThread[0] instanceof IllegalStateException, "Cross-thread use was not rejected");
            try { fallback.restore(input, null); throw new AssertionError("Null task accepted"); }
            catch (IllegalArgumentException expected) {}
        }
        try { new RestorationEngine(context, RestorationEngine.Backend.GPU); throw new AssertionError("Unsupported GPU accepted"); }
        catch (IllegalStateException expected) {}
        CompatibilityList.supported = true;
        Interpreter.gpuCalls = 0;
        Interpreter.failGpuOnSecondPatch = true;
        RestorationEngine failedFallback = new RestorationEngine(context, RestorationEngine.Backend.AUTO);
        Interpreter.failCpuOnInit = true;
        try { failedFallback.restore(input, RestorationEngine.Task.DENOISING); throw new AssertionError("CPU initialization failure was ignored"); }
        catch (IllegalStateException expected) {
            require(expected.getMessage().contains("CPU initialization"), "Unexpected initialization error");
        }
        try { failedFallback.restore(input, RestorationEngine.Task.DENOISING); throw new AssertionError("Engine accepted work after failed fallback"); }
        catch (IllegalStateException expected) { require(expected.getMessage().contains("closed"), "Failed engine was not closed"); }
        failedFallback.close();
        Interpreter.failCpuOnInit = false;
        Interpreter.failGpuOnSecondPatch = false;
        Interpreter.invalidDefaultGpuOutput = true;
        Interpreter.gpuCalls = Interpreter.cpuCalls = 0;
        try (RestorationEngine gpu = new RestorationEngine(context, RestorationEngine.Backend.GPU)) {
            RestorationEngine.Result recovered = gpu.restore(input, RestorationEngine.Task.DENOISING);
            require(recovered.backend == RestorationEngine.Backend.GPU && recovered.fallbackReason == null,
                    "OpenGL recovery should still report GPU");
            require(Interpreter.gpuCalls == 3 && Interpreter.cpuCalls == 0,
                    "Expected one invalid GPU patch then a complete OpenGL retry");
            require(recovered.bitmap.getPixel(256, 0) == 0xff536781, "OpenGL retry did not restore the image");
        }
        Interpreter.invalidDefaultGpuOutput = false;
        byte[] invalidEmbedding = new byte[1024];
        java.nio.ByteBuffer.wrap(invalidEmbedding).order(java.nio.ByteOrder.LITTLE_ENDIAN).putFloat(Float.NaN);
        Files.write(assets.resolve("denoising.bin"), invalidEmbedding);
        Interpreter.gpuCalls = Interpreter.cpuCalls = 0;
        try (RestorationEngine invalid = new RestorationEngine(context, RestorationEngine.Backend.AUTO)) {
            try { invalid.restore(input, RestorationEngine.Task.DENOISING); throw new AssertionError("Invalid embedding accepted"); }
            catch (java.io.IOException expected) { require(expected.getMessage().contains("non-finite"), "Unexpected embedding error"); }
            require(Interpreter.gpuCalls == 0 && Interpreter.cpuCalls == 0, "Invalid embedding reached inference");
        }
        System.out.println("PASS: AUTO initialization and mid-image retry, CPU recomputation, explicit GPU error, lifecycle and thread checks");
    }
}
