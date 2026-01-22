package com.example.photoeditor;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.yalantis.ucrop.UCrop;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import jp.co.cyberagent.android.gpuimage.GPUImage;
import jp.co.cyberagent.android.gpuimage.filter.GPUImageBrightnessFilter;
import jp.co.cyberagent.android.gpuimage.filter.GPUImageContrastFilter;
import jp.co.cyberagent.android.gpuimage.filter.GPUImageExposureFilter;
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilter;
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilterGroup;
import jp.co.cyberagent.android.gpuimage.filter.GPUImageGaussianBlurFilter;
import jp.co.cyberagent.android.gpuimage.filter.GPUImageSaturationFilter;

public class MainActivity extends AppCompatActivity {
    private ImageView imageView;
    private FrameLayout photoStage;
    private FrameLayout overlayContainer;
    private DrawingView drawingView;
    private View adjustmentsPanel;
    private View filterGroup;
    private View brushColorGroup;
    private MaterialButton compareButton;

    private Bitmap originalBitmap;
    private Bitmap currentBitmap;
    private Bitmap previewBitmap;
    private GPUImageFilter currentFilter = new GPUImageFilter();
    private Uri currentImageUri;

    private float brightnessValue = 0f;
    private float contrastValue = 1f;
    private float exposureValue = 0f;
    private float saturationValue = 1f;
    private float blurValue = 0f;

    private float scaleFactor = 1f;
    private ScaleGestureDetector scaleGestureDetector;
    private boolean isDrawingMode = false;
    private int previewRequestId = 0;

    private ActivityResultLauncher<String> pickImageLauncher;
    private ActivityResultLauncher<Void> cameraLauncher;
    private ActivityResultLauncher<android.content.Intent> cropLauncher;
    private ActivityResultLauncher<String> writePermissionLauncher;
    private ActivityResultLauncher<String> cameraPermissionLauncher;

    private final OkHttpClient client = new OkHttpClient();
    private static final String UPLOAD_URL = "http://192.168.1.1:5000/upload";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupActivityResultLaunchers();
        setupToolButtons();
        setupAdjustments();
        setupCompareButton();
        setupZoom();
    }

    private void bindViews() {
        imageView = findViewById(R.id.imageView);
        photoStage = findViewById(R.id.photoStage);
        overlayContainer = findViewById(R.id.overlayContainer);
        drawingView = findViewById(R.id.drawingView);
        adjustmentsPanel = findViewById(R.id.adjustmentsPanel);
        filterGroup = findViewById(R.id.filterGroup);
        brushColorGroup = findViewById(R.id.brushColorGroup);
        compareButton = findViewById(R.id.compareButton);
        drawingView.setDrawingEnabled(false);
    }

    private void setupActivityResultLaunchers() {
        pickImageLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            uri -> {
                if (uri != null) {
                    handleImagePicked(uri);
                }
            }
        );

        cropLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri resultUri = UCrop.getOutput(result.getData());
                    if (resultUri != null) {
                        handleImagePicked(resultUri);
                    }
                } else if (result.getData() != null) {
                    Throwable error = UCrop.getError(result.getData());
                    if (error != null) {
                        Toast.makeText(this, error.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                }
            }
        );
        
        cameraLauncher = registerForActivityResult(
            new ActivityResultContracts.TakePicturePreview(),
            bitmap -> {
                if (bitmap != null) {
                    handleBitmapImage(bitmap);
                }
            }
        );

        writePermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            isGranted -> {
                if (isGranted) {
                    saveImageToGallery();
                } else {
                    Toast.makeText(this, "Storage permission is required to save.", Toast.LENGTH_SHORT).show();
                }
            }
        );

        cameraPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            isGranted -> {
                if (isGranted) {
                    openCamera();
                } else {
                    Toast.makeText(this, "Camera permission is required to take photos.", Toast.LENGTH_SHORT).show();
                }
            }
        );
    }

    private void setupToolButtons() {
        findViewById(R.id.btnPick).setOnClickListener(v -> openImagePicker());
        findViewById(R.id.btnCamera).setOnClickListener(v -> requestCamera());
        findViewById(R.id.btnCrop).setOnClickListener(v -> showCropOptions());
        findViewById(R.id.btnAdjust).setOnClickListener(v -> toggleFilterPanel());
        findViewById(R.id.btnDraw).setOnClickListener(v -> toggleDrawingMode());
        findViewById(R.id.btnText).setOnClickListener(v -> showAddTextDialog());
        findViewById(R.id.btnSticker).setOnClickListener(v -> showEmojiPicker());
        findViewById(R.id.btnSave).setOnClickListener(v -> requestSave());
        findViewById(R.id.btnUpload).setOnClickListener(v -> uploadImage());
    }

    private void setupAdjustments() {
        SeekBar seekBrightness = findViewById(R.id.seekBrightness);
        SeekBar seekContrast = findViewById(R.id.seekContrast);
        SeekBar seekExposure = findViewById(R.id.seekExposure);
        SeekBar seekSaturation = findViewById(R.id.seekSaturation);
        SeekBar seekBlur = findViewById(R.id.seekBlur);

        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (seekBar == seekBrightness) {
                    brightnessValue = (progress - 100f) / 100f;
                } else if (seekBar == seekContrast) {
                    contrastValue = progress / 100f;
                } else if (seekBar == seekExposure) {
                    exposureValue = (progress - 100f) / 50f;
                } else if (seekBar == seekSaturation) {
                    saturationValue = progress / 100f;
                } else if (seekBar == seekBlur) {
                    blurValue = progress / 10f;
                }
                applyFilters();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        };

        seekBrightness.setOnSeekBarChangeListener(listener);
        seekContrast.setOnSeekBarChangeListener(listener);
        seekExposure.setOnSeekBarChangeListener(listener);
        seekSaturation.setOnSeekBarChangeListener(listener);
        seekBlur.setOnSeekBarChangeListener(listener);

        findViewById(R.id.btnColorWhite).setOnClickListener(v -> drawingView.setBrushColor(Color.WHITE));
        findViewById(R.id.btnColorRed).setOnClickListener(v -> drawingView.setBrushColor(Color.RED));
        findViewById(R.id.btnColorGreen).setOnClickListener(v -> drawingView.setBrushColor(Color.GREEN));
        findViewById(R.id.btnColorBlue).setOnClickListener(v -> drawingView.setBrushColor(Color.BLUE));
    }

    private void setupCompareButton() {
        compareButton.setOnTouchListener((v, event) -> {
            if (originalBitmap == null || currentBitmap == null) {
                return false;
            }
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                showOriginalPreview();
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                showEditedPreview();
                return true;
            }
            return false;
        });
    }

    private void setupZoom() {
        scaleGestureDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                scaleFactor *= detector.getScaleFactor();
                scaleFactor = Math.max(1f, Math.min(scaleFactor, 4f));
                photoStage.setScaleX(scaleFactor);
                photoStage.setScaleY(scaleFactor);
                return true;
            }
        });

        photoStage.setOnTouchListener((v, event) -> {
            scaleGestureDetector.onTouchEvent(event);
            return false;
        });
    }

    private void openImagePicker() {
        pickImageLauncher.launch("image/*");
    }

    private void requestCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
            return;
        }
        openCamera();
    }

    private void openCamera() {
        cameraLauncher.launch(null);
    }

    private void handleBitmapImage(Bitmap bitmap) {
        Bitmap processed = ImageUtils.ensureArgb8888(bitmap);
        originalBitmap = processed;
        currentBitmap = processed;
        currentImageUri = null; // No URI for direct camera capture usually, or handle temp file
        resetEdits();
        photoStage.post(this::applyFilters);
    }

    private void handleImagePicked(Uri uri) {
        try {
            Bitmap bitmap = ImageUtils.loadBitmapFromUri(this, uri);
            bitmap = ImageUtils.ensureArgb8888(bitmap);
            if (bitmap == null) {
                Toast.makeText(this, "Unable to load image.", Toast.LENGTH_SHORT).show();
                return;
            }
            originalBitmap = bitmap;
            currentBitmap = bitmap;
            currentImageUri = uri;
            resetEdits();
            photoStage.post(this::applyFilters);
        } catch (Exception e) {
            Toast.makeText(this, "Failed to load image.", Toast.LENGTH_SHORT).show();
        }
    }

    private void showCropOptions() {
        if (currentImageUri == null) {
            Toast.makeText(this, "Pick an image first.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] options = {"Free", "1:1", "4:3", "16:9"};
        new MaterialAlertDialogBuilder(this)
            .setTitle("Crop")
            .setItems(options, (dialog, which) -> {
                if (which == 0) {
                    startCrop(currentImageUri, 0f, 0f);
                } else if (which == 1) {
                    startCrop(currentImageUri, 1f, 1f);
                } else if (which == 2) {
                    startCrop(currentImageUri, 4f, 3f);
                } else if (which == 3) {
                    startCrop(currentImageUri, 16f, 9f);
                }
            })
            .show();
    }

    private void startCrop(Uri source, float ratioX, float ratioY) {
        Uri destination = Uri.fromFile(new File(getCacheDir(), "crop_" + System.currentTimeMillis() + ".jpg"));
        UCrop.Options options = new UCrop.Options();
        options.setCompressionFormat(Bitmap.CompressFormat.JPEG);
        options.setCompressionQuality(95);
        if (ratioX <= 0f || ratioY <= 0f) {
            options.setFreeStyleCropEnabled(true);
        } else {
            options.setFreeStyleCropEnabled(false);
        }
        UCrop uCrop = UCrop.of(source, destination).withOptions(options);
        if (ratioX > 0f && ratioY > 0f) {
            uCrop = uCrop.withAspectRatio(ratioX, ratioY);
        }
        cropLauncher.launch(uCrop.getIntent(this));
    }

    private void toggleFilterPanel() {
        if (currentBitmap == null) {
            Toast.makeText(this, "Pick an image first.", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean shouldShow = adjustmentsPanel.getVisibility() != View.VISIBLE
            || filterGroup.getVisibility() != View.VISIBLE;
        if (shouldShow) {
            adjustmentsPanel.setVisibility(View.VISIBLE);
            filterGroup.setVisibility(View.VISIBLE);
            brushColorGroup.setVisibility(View.GONE);
        } else {
            adjustmentsPanel.setVisibility(View.GONE);
        }
        isDrawingMode = false;
        drawingView.setDrawingEnabled(false);
    }

    private void toggleDrawingMode() {
        if (currentBitmap == null) {
            Toast.makeText(this, "Pick an image first.", Toast.LENGTH_SHORT).show();
            return;
        }
        isDrawingMode = !isDrawingMode;
        drawingView.setDrawingEnabled(isDrawingMode);
        if (isDrawingMode) {
            adjustmentsPanel.setVisibility(View.VISIBLE);
            filterGroup.setVisibility(View.GONE);
            brushColorGroup.setVisibility(View.VISIBLE);
        } else {
            brushColorGroup.setVisibility(View.GONE);
            adjustmentsPanel.setVisibility(View.GONE);
        }
    }

    private void showAddTextDialog() {
        if (currentBitmap == null) {
            Toast.makeText(this, "Pick an image first.", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);

        EditText editText = new EditText(this);
        editText.setHint("Enter text");
        layout.addView(editText);

        final int[] selectedColor = {Color.WHITE};
        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        layout.addView(colorRow);

        int[] colors = {Color.WHITE, Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
        for (int color : colors) {
            View colorView = new View(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, padding, 1f);
            params.setMargins(8, 16, 8, 0);
            colorView.setLayoutParams(params);
            colorView.setBackgroundColor(color);
            colorView.setOnClickListener(v -> selectedColor[0] = color);
            colorRow.addView(colorView);
        }

        new MaterialAlertDialogBuilder(this)
            .setTitle("Add Text")
            .setView(layout)
            .setPositiveButton("Add", (dialog, which) -> {
                String text = editText.getText().toString().trim();
                if (!text.isEmpty()) {
                    addTextOverlay(text, selectedColor[0]);
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void showEmojiPicker() {
        if (currentBitmap == null) {
            Toast.makeText(this, "Pick an image first.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] emojis = {"😀", "😎", "😍", "🔥", "🎉", "⭐", "🌈", "❤️"};
        new MaterialAlertDialogBuilder(this)
            .setTitle("Choose Emoji")
            .setItems(emojis, (dialog, which) -> addEmojiOverlay(emojis[which]))
            .show();
    }

    private void addTextOverlay(String text, @ColorInt int color) {
        TextView textView = new TextView(this);
        textView.setText(text);
        textView.setTextColor(color);
        textView.setTextSize(24f);
        textView.setX(100f);
        textView.setY(100f);
        textView.setOnTouchListener(new DragTouchListener());
        overlayContainer.addView(textView);
    }

    private void addEmojiOverlay(String emoji) {
        TextView textView = new TextView(this);
        textView.setText(emoji);
        textView.setTextSize(36f);
        textView.setX(100f);
        textView.setY(100f);
        textView.setOnTouchListener(new DragTouchListener());
        overlayContainer.addView(textView);
    }

    private void applyFilters() {
        List<GPUImageFilter> filters = new ArrayList<>();
        if (Math.abs(brightnessValue) > 0.01f) {
            filters.add(new GPUImageBrightnessFilter(brightnessValue));
        }
        if (Math.abs(contrastValue - 1f) > 0.01f) {
            filters.add(new GPUImageContrastFilter(contrastValue));
        }
        if (Math.abs(exposureValue) > 0.01f) {
            filters.add(new GPUImageExposureFilter(exposureValue));
        }
        if (Math.abs(saturationValue - 1f) > 0.01f) {
            filters.add(new GPUImageSaturationFilter(saturationValue));
        }
        if (blurValue > 0.1f) {
            filters.add(new GPUImageGaussianBlurFilter(blurValue));
        }

        if (filters.isEmpty()) {
            currentFilter = new GPUImageFilter();
        } else {
            currentFilter = new GPUImageFilterGroup(filters);
        }
        renderPreviewAsync();
    }

    private void showOriginalPreview() {
        overlayContainer.setVisibility(View.GONE);
        imageView.setImageBitmap(originalBitmap);
    }

    private void showEditedPreview() {
        if (currentBitmap == null) {
            return;
        }
        overlayContainer.setVisibility(View.VISIBLE);
        if (previewBitmap != null) {
            imageView.setImageBitmap(previewBitmap);
        } else {
            imageView.setImageBitmap(currentBitmap);
        }
    }

    private void resetEdits() {
        brightnessValue = 0f;
        contrastValue = 1f;
        exposureValue = 0f;
        saturationValue = 1f;
        blurValue = 0f;
        previewBitmap = null;
        drawingView.clear();
        clearOverlays();
        scaleFactor = 1f;
        photoStage.setScaleX(scaleFactor);
        photoStage.setScaleY(scaleFactor);
        adjustmentsPanel.setVisibility(View.GONE);
        filterGroup.setVisibility(View.VISIBLE);
        brushColorGroup.setVisibility(View.GONE);
        drawingView.setDrawingEnabled(false);
        isDrawingMode = false;
        applyFilters();
    }

    private void clearOverlays() {
        overlayContainer.removeAllViews();
        overlayContainer.addView(drawingView);
        drawingView.clear();
    }

    private void requestSave() {
        if (currentBitmap == null) {
            Toast.makeText(this, "Pick an image first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
                writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
                return;
            }
        }
        saveImageToGallery();
    }

    private void saveImageToGallery() {
        Bitmap finalBitmap = renderFinalBitmap();
        if (finalBitmap == null) {
            Toast.makeText(this, "Unable to render image.", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            boolean saved = ImageUtils.saveBitmapToGallery(this, finalBitmap);
            runOnUiThread(() -> {
                if (saved) {
                    Toast.makeText(this, "Saved to gallery.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Save failed.", Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void uploadImage() {
        Bitmap finalBitmap = renderFinalBitmap();
        if (finalBitmap == null) {
            Toast.makeText(this, "No image to upload.", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "Uploading...", Toast.LENGTH_SHORT).show();

        new Thread(() -> {
            try {
                // Convert bitmap to byte array
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, bos);
                byte[] bitmapData = bos.toByteArray();

                RequestBody requestBody = new MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("image", "upload.jpg",
                                RequestBody.create(bitmapData, MediaType.get("image/jpeg")))
                        .build();

                Request request = new Request.Builder()
                        .url(UPLOAD_URL)
                        .post(requestBody)
                        .build();

                client.newCall(request).enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Upload failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                    }

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        runOnUiThread(() -> {
                            if (response.isSuccessful()) {
                                Toast.makeText(MainActivity.this, "Upload successful!", Toast.LENGTH_SHORT).show();
                            } else {
                                Toast.makeText(MainActivity.this, "Server error: " + response.code(), Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }


    private Bitmap renderFinalBitmap() {
        if (currentBitmap == null) {
            return null;
        }
        GPUImage gpuImage = new GPUImage(this);
        gpuImage.setImage(currentBitmap);
        gpuImage.setFilter(currentFilter);
        Bitmap filteredBitmap = gpuImage.getBitmapWithFilterApplied();

        Bitmap overlayBitmap = renderOverlayBitmap();
        if (overlayBitmap == null) {
            return filteredBitmap;
        }

        Bitmap result = Bitmap.createBitmap(
            filteredBitmap.getWidth(),
            filteredBitmap.getHeight(),
            Bitmap.Config.ARGB_8888
        );
        Canvas canvas = new Canvas(result);
        canvas.drawBitmap(filteredBitmap, 0f, 0f, null);

        Matrix matrix = new Matrix();
        float scaleX = filteredBitmap.getWidth() / (float) overlayBitmap.getWidth();
        float scaleY = filteredBitmap.getHeight() / (float) overlayBitmap.getHeight();
        matrix.postScale(scaleX, scaleY);
        canvas.drawBitmap(overlayBitmap, matrix, null);
        return result;
    }

    private void renderPreviewAsync() {
        if (currentBitmap == null) {
            return;
        }
        int requestId = ++previewRequestId;
        Bitmap source = currentBitmap;
        GPUImageFilter filter = currentFilter;
        new Thread(() -> {
            GPUImage gpuImage = new GPUImage(this);
            gpuImage.setImage(source);
            gpuImage.setFilter(filter);
            Bitmap filtered = gpuImage.getBitmapWithFilterApplied();
            runOnUiThread(() -> {
                if (requestId != previewRequestId) {
                    return;
                }
                previewBitmap = filtered;
                showEditedPreview();
            });
        }).start();
    }

    private Bitmap renderOverlayBitmap() {
        if (overlayContainer.getWidth() == 0 || overlayContainer.getHeight() == 0) {
            return null;
        }
        float prevScaleX = photoStage.getScaleX();
        float prevScaleY = photoStage.getScaleY();
        photoStage.setScaleX(1f);
        photoStage.setScaleY(1f);

        Bitmap overlayBitmap = Bitmap.createBitmap(
            overlayContainer.getWidth(),
            overlayContainer.getHeight(),
            Bitmap.Config.ARGB_8888
        );
        Canvas canvas = new Canvas(overlayBitmap);
        overlayContainer.draw(canvas);

        photoStage.setScaleX(prevScaleX);
        photoStage.setScaleY(prevScaleY);
        return overlayBitmap;
    }

    private static class DragTouchListener implements View.OnTouchListener {
        private float dX;
        private float dY;

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    dX = v.getX() - event.getRawX();
                    dY = v.getY() - event.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    v.setX(event.getRawX() + dX);
                    v.setY(event.getRawY() + dY);
                    return true;
                default:
                    return false;
            }
        }
    }
}
