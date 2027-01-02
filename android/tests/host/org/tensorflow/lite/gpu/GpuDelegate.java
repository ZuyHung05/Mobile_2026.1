package org.tensorflow.lite.gpu;
public class GpuDelegate implements AutoCloseable {
    public static class Options {
        public enum GpuBackend { OPENGL }
        GpuBackend backend;
        public void setPrecisionLossAllowed(boolean allowed) {}
        public void setForceBackend(GpuBackend backend) { this.backend = backend; }
    }
    public final boolean openGl;
    public GpuDelegate(Options options) { openGl = options.backend == Options.GpuBackend.OPENGL; }
    public void close() {}
}
