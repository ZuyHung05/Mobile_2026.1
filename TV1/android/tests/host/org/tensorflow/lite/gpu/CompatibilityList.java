package org.tensorflow.lite.gpu;
public class CompatibilityList implements AutoCloseable {
    public static boolean supported = true;
    public boolean isDelegateSupportedOnThisDevice() { return supported; }
    public GpuDelegate.Options getBestOptionsForThisDevice() { return new GpuDelegate.Options(); }
    public void close() {}
}
