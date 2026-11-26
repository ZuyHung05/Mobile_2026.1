package org.tensorflow.lite.gpu;
public class GpuDelegate implements AutoCloseable {
    public static class Options { public void setPrecisionLossAllowed(boolean allowed) {} }
    public GpuDelegate(Options options) {}
    public void close() {}
}
