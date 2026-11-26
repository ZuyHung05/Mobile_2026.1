package android.content.res;
import java.io.*;
public class AssetManager {
    private final File root;
    public AssetManager(File root) { this.root = root; }
    public InputStream open(String name) throws IOException { return new FileInputStream(new File(root, name)); }
    public AssetFileDescriptor openFd(String name) throws IOException { return new AssetFileDescriptor(new File(root, name)); }
}
