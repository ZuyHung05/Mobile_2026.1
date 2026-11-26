package vn.tv1.demo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import vn.tv1.restoration.RestorationEngine;

public final class MainActivity extends Activity {
    private static final int PICK_IMAGE = 1;
    private static final int SAVE_IMAGE = 2;
    private static final String[] TASK_LABELS = {"Denoising", "Deraining", "Dehazing", "Deblurring", "Low-light"};
    private static final String[] SAMPLE_ASSETS = {"denoising.png", "deraining.png", "dehazing.jpg", "deblurring.png", "low_light.png"};
    private static final RestorationEngine.Task[] TASKS = {
            RestorationEngine.Task.DENOISING, RestorationEngine.Task.DERAINING,
            RestorationEngine.Task.DEHAZING, RestorationEngine.Task.DEBLURRING, RestorationEngine.Task.LOW_LIGHT
    };
    private static final RestorationEngine.Backend[] BACKENDS = {
            RestorationEngine.Backend.CPU, RestorationEngine.Backend.GPU, RestorationEngine.Backend.AUTO
    };
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Spinner sampleSpinner, taskSpinner, backendSpinner;
    private Button sampleButton, pickButton, restoreButton, saveButton;
    private TextView status, dimensions, resultInfo;
    private ImageView inputView, outputView;
    private Bitmap inputBitmap, outputBitmap;
    private boolean busy;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        createInterface();
        loadSample(0);
    }

    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + .5f); }

    private TextView text(String value, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.rgb(28, 40, 54));
        if (bold) view.setTypeface(null, android.graphics.Typeface.BOLD);
        return view;
    }

    private Spinner spinner(String[] options) {
        Spinner view = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        view.setAdapter(adapter);
        return view;
    }

    private Button button(String title) {
        Button view = new Button(this);
        view.setText(title);
        view.setAllCaps(false);
        return view;
    }

    private ImageView imageView() {
        ImageView view = new ImageView(this);
        view.setBackgroundColor(Color.rgb(232, 237, 241));
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setAdjustViewBounds(false);
        view.setContentDescription("Ảnh phục hồi");
        return view;
    }

    private void createInterface() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18), dp(20), dp(18), dp(28));
        page.setBackgroundColor(Color.rgb(247, 249, 251));
        scroll.addView(page);
        page.addView(text("TV1 · Image Restoration", 23, true));
        page.addView(text("Chọn ảnh, tác vụ và bộ xử lý", 14, false));

        page.addView(text("Ảnh mẫu", 16, true));
        sampleSpinner = spinner(TASK_LABELS);
        page.addView(sampleSpinner);
        LinearLayout actions = new LinearLayout(this);
        sampleButton = button("Dùng ảnh mẫu");
        pickButton = button("Chọn ảnh");
        actions.addView(sampleButton, new LinearLayout.LayoutParams(0, dp(52), 1));
        actions.addView(pickButton, new LinearLayout.LayoutParams(0, dp(52), 1));
        page.addView(actions);
        page.addView(text("Tác vụ", 16, true));
        taskSpinner = spinner(TASK_LABELS);
        page.addView(taskSpinner);
        page.addView(text("Bộ xử lý", 16, true));
        backendSpinner = spinner(new String[]{"CPU", "GPU", "AUTO"});
        page.addView(backendSpinner);
        backendSpinner.setSelection(2);

        restoreButton = button("Restore");
        page.addView(restoreButton, new LinearLayout.LayoutParams(-1, dp(56)));
        status = text("", 14, false);
        status.setPadding(0, dp(8), 0, dp(8));
        page.addView(status);
        dimensions = text("", 14, false);
        page.addView(dimensions);
        page.addView(text("Ảnh đầu vào", 17, true));
        inputView = imageView();
        inputView.setContentDescription("Ảnh đầu vào");
        page.addView(inputView, new LinearLayout.LayoutParams(-1, dp(240)));
        page.addView(text("Ảnh sau phục hồi", 17, true));
        outputView = imageView();
        outputView.setContentDescription("Ảnh sau phục hồi");
        page.addView(outputView, new LinearLayout.LayoutParams(-1, dp(240)));
        resultInfo = text("Chưa có kết quả", 14, false);
        resultInfo.setPadding(0, dp(8), 0, dp(8));
        page.addView(resultInfo);
        saveButton = button("Lưu ảnh kết quả");
        page.addView(saveButton, new LinearLayout.LayoutParams(-1, dp(52)));
        setContentView(scroll);

        sampleButton.setOnClickListener(v -> loadSample(sampleSpinner.getSelectedItemPosition()));
        pickButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, PICK_IMAGE);
        });
        restoreButton.setOnClickListener(v -> restore());
        saveButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/png");
            intent.putExtra(Intent.EXTRA_TITLE, "restored.png");
            startActivityForResult(intent, SAVE_IMAGE);
        });
        setBusy(false);
    }

    private void setBusy(boolean value) {
        busy = value;
        sampleSpinner.setEnabled(!value);
        taskSpinner.setEnabled(!value);
        backendSpinner.setEnabled(!value);
        sampleButton.setEnabled(!value);
        pickButton.setEnabled(!value);
        restoreButton.setEnabled(!value && inputBitmap != null);
        saveButton.setEnabled(!value && outputBitmap != null);
    }

    private interface ImageLoader { Bitmap load() throws IOException; }

    private void loadSample(int index) {
        taskSpinner.setSelection(index);
        loadImage(() -> {
            try (InputStream stream = getAssets().open("demo/" + SAMPLE_ASSETS[index])) {
                Bitmap bitmap = BitmapFactory.decodeStream(stream);
                if (bitmap == null) throw new IOException("Không thể đọc ảnh mẫu");
                return bitmap;
            }
        });
    }

    private void loadImage(ImageLoader loader) {
        if (busy) return;
        setBusy(true);
        status.setText("Đang đọc ảnh…");
        worker.execute(() -> {
            try {
                Bitmap bitmap = loader.load();
                runOnUiThread(() -> {
                    if (isDestroyed()) { bitmap.recycle(); return; }
                    inputView.setImageDrawable(null);
                    outputView.setImageDrawable(null);
                    if (inputBitmap != null) inputBitmap.recycle();
                    if (outputBitmap != null) outputBitmap.recycle();
                    inputBitmap = bitmap;
                    outputBitmap = null;
                    inputView.setImageBitmap(bitmap);
                    long patches = patchCount(bitmap.getWidth()) * patchCount(bitmap.getHeight());
                    dimensions.setText("Kích thước: " + bitmap.getWidth() + " × " + bitmap.getHeight() + " px · " + patches + " patch");
                    resultInfo.setText("Chưa có kết quả");
                    status.setText("Ảnh đã sẵn sàng");
                    setBusy(false);
                });
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                showError("Không đọc được ảnh", error);
            }
        });
    }

    private long patchCount(int size) {
        return size <= 256 ? 1 : 1 + ((long) size - 256 + 223) / 224;
    }

    private void restore() {
        if (busy || inputBitmap == null) return;
        final Bitmap source = inputBitmap;
        final RestorationEngine.Task task = TASKS[taskSpinner.getSelectedItemPosition()];
        final RestorationEngine.Backend backend = BACKENDS[backendSpinner.getSelectedItemPosition()];
        outputView.setImageDrawable(null);
        if (outputBitmap != null) outputBitmap.recycle();
        outputBitmap = null;
        resultInfo.setText("Chưa có kết quả");
        setBusy(true);
        status.setText("Đang phục hồi ảnh…");
        worker.execute(() -> {
            long started = SystemClock.elapsedRealtime();
            try (RestorationEngine engine = new RestorationEngine(getApplicationContext(), backend)) {
                RestorationEngine.Result result = engine.restore(source, task);
                long elapsed = SystemClock.elapsedRealtime() - started;
                runOnUiThread(() -> {
                    if (isDestroyed()) { result.bitmap.recycle(); return; }
                    outputView.setImageDrawable(null);
                    if (outputBitmap != null) outputBitmap.recycle();
                    outputBitmap = result.bitmap;
                    outputView.setImageBitmap(outputBitmap);
                    String used = result.backend == RestorationEngine.Backend.GPU
                            ? "GPU delegate (có thể chạy kết hợp CPU)" : "CPU";
                    String info = "Backend: " + used + "\nThời gian: " + String.format(Locale.US, "%.2f", elapsed / 1000.0) + " giây";
                    if (result.fallbackReason != null) info += "\nFallback: " + result.fallbackReason;
                    resultInfo.setText(info);
                    status.setText("Đã hoàn tất");
                    setBusy(false);
                });
            } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError error) {
                showError("Không thể phục hồi ảnh", error);
            }
        });
    }

    private void showError(String heading, Throwable error) {
        String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        if (error.getCause() != null && error.getCause().getMessage() != null) {
            message += " · " + error.getCause().getMessage();
        }
        final String detail = message;
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            status.setText(heading + ": " + detail);
            setBusy(false);
        });
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == PICK_IMAGE) {
            loadImage(() -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri),
                    (decoder, info, source) -> decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)));
        } else if (requestCode == SAVE_IMAGE && outputBitmap != null && !busy) {
            Bitmap saved = outputBitmap;
            setBusy(true);
            status.setText("Đang lưu ảnh…");
            worker.execute(() -> {
                try (OutputStream stream = getContentResolver().openOutputStream(uri)) {
                    if (stream == null || !saved.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new IOException("Không ghi được file PNG");
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        status.setText("Đã lưu ảnh PNG");
                        setBusy(false);
                    });
                } catch (IOException | RuntimeException error) {
                    showError("Không lưu được ảnh", error);
                }
            });
        }
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }
}
