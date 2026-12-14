package org.tensorflow.lite;
import java.nio.ByteBuffer;
import java.util.Map;
import org.tensorflow.lite.gpu.GpuDelegate;
public class Interpreter implements AutoCloseable {
    public static boolean failGpuOnSecondPatch;
    public static boolean failCpuOnInit;
    public static boolean invalidDefaultGpuOutput;
    public static int cpuCalls;
    public static int gpuCalls;
    public static class Options {
        boolean gpu;
        public Options setNumThreads(int count) { return this; }
        boolean openGl;
        public Options addDelegate(GpuDelegate delegate) { gpu = true; openGl = delegate.openGl; return this; }
    }
    private final boolean gpu;
    private final boolean openGl;
    public Interpreter(ByteBuffer model, Options options) {
        gpu = options.gpu;
        openGl = options.openGl;
        if (!gpu && failCpuOnInit) throw new IllegalStateException("injected CPU initialization failure");
    }
    public void allocateTensors() {}
    public int getInputTensorCount() { return 2; }
    public int getOutputTensorCount() { return 1; }
    public Tensor getInputTensor(int index) { return index == 0 ? new Tensor(1, 256, 256, 3) : new Tensor(1, 256); }
    public Tensor getOutputTensor(int index) { return new Tensor(1, 256, 256, 3); }
    public void runForMultipleInputsOutputs(Object[] inputs, Map<Integer, Object> outputs) {
        if (gpu) {
            gpuCalls++;
            if (failGpuOnSecondPatch && gpuCalls == 2) throw new IllegalStateException("injected GPU failure");
        } else cpuCalls++;
        ByteBuffer source = (ByteBuffer) inputs[0];
        ByteBuffer destination = (ByteBuffer) outputs.get(0);
        for (int i = 0; i < 256 * 256 * 3; i++) {
            destination.putFloat(gpu && !openGl ? (invalidDefaultGpuOutput ? Float.NaN : 0f) : source.getFloat());
        }
    }
    public void close() {}
}
