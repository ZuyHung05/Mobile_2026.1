package android.content.res;
import java.io.*;
public class AssetFileDescriptor {
    private final File file;
    public AssetFileDescriptor(File file) { this.file = file; }
    public FileInputStream createInputStream() throws IOException { return new FileInputStream(file); }
    public long getStartOffset() { return 0; }
    public long getDeclaredLength() { return file.length(); }
    public void close() {}
}
