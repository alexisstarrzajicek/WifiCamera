package com.joyhonest.jh_camera;

import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioFormat;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.joyhonest.wifination.wifination;

import org.simple.eventbus.EventBus;
import org.simple.eventbus.Subscriber;
import org.simple.eventbus.ThreadMode;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

//import org.simple.eventbus.EventBus;
//import org.simple.eventbus.Subscriber;


//import com.joyhonest.wifination.wifination;

//import org.simple.eventbus.EventBus;


public class  StartActivity extends AppCompatActivity {
    private static final int EXPOSURE_MIN = -3;
    private static final int EXPOSURE_MAX = 3;
    private static final int MIN_DIGITAL_GAIN_TENTHS = 10;
    private static final int MAX_DIGITAL_GAIN_TENTHS = 40;
    private static final int DIGITAL_GAIN_STEP_TENTHS = 5;
    private static final int MIN_ZOOM_TENTHS = 10;
    private static final int MAX_ZOOM_TENTHS = 40;
    private static final int ZOOM_STEP_TENTHS = 5;
    private static final int WRITE_STORAGE_REQUEST = 1;
    private static final long LIVE_PREVIEW_UPDATE_INTERVAL_MS = 400L;
    private static final long CAPTURE_TIMER_TICK_MS = 250L;

    private static final class CaptureResult {
        final Bitmap bitmap;
        final long elapsedMs;
        final int generation;

        CaptureResult(Bitmap bitmap, long elapsedMs, int generation) {
            this.bitmap = bitmap;
            this.elapsedMs = elapsedMs;
            this.generation = generation;
        }
    }

    private  String TAG = "Wifi_Camera";
    ImageView  DispImageView;
    volatile boolean  bPlaying = false;
    Button   button_play;
    Button   button_PCM;
    Button   button_PCM_Stop;
    private Button button_capture;
    private Button accumulationMinus;
    private Button accumulationPlus;
    private Button averageMinus;
    private Button averagePlus;
    private Button gainMinus;
    private Button gainPlus;
    private Button zoomMinus;
    private Button zoomPlus;
    private SeekBar exposureSeekBar;
    private TextView exposureValue;
    private TextView accumulationCountText;
    private TextView averageCountText;
    private TextView gainValue;
    private TextView zoomValue;
    private View photoReviewOverlay;
    private TextView reviewTitleText;
    private ImageView reviewImageView;
    private Button deletePhotoButton;
    private Button keepPhotoButton;
    private volatile int previewExposureStepIndex = 1;
    private volatile int photoAverageStepIndex = 0;
    private volatile int digitalGainTenths = 10;
    private volatile int zoomTenths = 10;
    private final Object frameProcessingLock = new Object();
    private final ExecutorService photoSaveExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int frameWidth;
    private int frameHeight;
    private int frameBufferRows;
    private int[] frameBuffer;
    private int[] accumulationPixels;
    private int accumulationFrames;
    private long accumulationStartMs;
    private long lastPreviewUpdateMs;
    private volatile int accumulationGeneration;
    private boolean captureActive;
    private boolean captureFinalizing;
    private volatile boolean captureInProgress;
    private int captureGeneration;
    private long captureSubExposureMs;
    private long captureTargetDurationMs;
    private long captureStartMs;
    private long captureSubExposureStartMs;
    private long lastCapturePreviewUpdateMs;
    private int[] captureSubExposurePixels;
    private int captureSubExposureFrames;
    private int[] averageRedSums;
    private int[] averageGreenSums;
    private int[] averageBlueSums;
    private int completedSubExposures;
    private volatile boolean isReviewingPhoto;
    private Bitmap pendingReviewBitmap;
    private boolean saveInProgress;
    private boolean pendingKeepPhotoPermission;

    private final Runnable captureTimerRunnable = new Runnable() {
        @Override
        public void run() {
            if (!captureInProgress || isFinishing() || isDestroyed()) {
                return;
            }

            long nowMs = SystemClock.elapsedRealtime();
            boolean shouldFinalize = false;
            int generationToFinalize = 0;
            long elapsedMs;
            long targetMs;

            synchronized (frameProcessingLock) {
                if (!captureActive || captureFinalizing) {
                    return;
                }
                elapsedMs = nowMs - captureStartMs;
                targetMs = captureTargetDurationMs;
                if (targetMs > 0L && elapsedMs >= targetMs && hasCapturedAnyFramesLocked()) {
                    captureFinalizing = true;
                    generationToFinalize = captureGeneration;
                    shouldFinalize = true;
                }
            }

            if (shouldFinalize) {
                button_capture.setEnabled(false);
                button_capture.setText(R.string.processing_photo);
                final int expectedGeneration = generationToFinalize;
                photoSaveExecutor.execute(() -> {
                    CaptureResult result;
                    synchronized (frameProcessingLock) {
                        result = finalizeCaptureLocked(false, SystemClock.elapsedRealtime(), expectedGeneration);
                    }
                    if (result != null) {
                        runOnUiThread(() -> onCaptureCompleted(result));
                    }
                });
                return;
            }

            updateCaptureProgressLabel(elapsedMs, targetMs);
            mainHandler.postDelayed(this, CAPTURE_TIMER_TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_start);

        EventBus.getDefault().register(this);
        wifination.naSetContext(getApplicationContext());
        button_play = findViewById(R.id.btn_Play);
        button_PCM = findViewById(R.id.btn_PCM);
        button_PCM_Stop = findViewById(R.id.btn_PCM_Stop);
        button_capture = findViewById(R.id.btn_Capture);
        accumulationMinus = findViewById(R.id.btn_accumulation_minus);
        accumulationPlus = findViewById(R.id.btn_accumulation_plus);
        averageMinus = findViewById(R.id.btn_average_minus);
        averagePlus = findViewById(R.id.btn_average_plus);
        gainMinus = findViewById(R.id.btn_gain_minus);
        gainPlus = findViewById(R.id.btn_gain_plus);
        zoomMinus = findViewById(R.id.btn_zoom_minus);
        zoomPlus = findViewById(R.id.btn_zoom_plus);
        exposureSeekBar = findViewById(R.id.seekbar_exposure);
        exposureValue = findViewById(R.id.text_exposure_value);
        accumulationCountText = findViewById(R.id.text_accumulation_count);
        averageCountText = findViewById(R.id.text_average_count);
        gainValue = findViewById(R.id.text_gain_value);
        zoomValue = findViewById(R.id.text_zoom_value);
        photoReviewOverlay = findViewById(R.id.photo_review_overlay);
        reviewTitleText = findViewById(R.id.text_review_title);
        reviewImageView = findViewById(R.id.image_photo_review);
        deletePhotoButton = findViewById(R.id.btn_delete_photo);
        keepPhotoButton = findViewById(R.id.btn_keep_photo);
        updatePreviewExposureLabel();
        updatePhotoAverageLabel();
        updateDigitalGainLabel();
        updateZoomLabel();
        exposureSeekBar.setMax(EXPOSURE_MAX - EXPOSURE_MIN);
        exposureSeekBar.setProgress(-EXPOSURE_MIN);
        exposureSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    exposureValue.setText(getString(R.string.exposure_value, progress + EXPOSURE_MIN));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (bPlaying) {
                    wifination.naSetDeviceEV(seekBar.getProgress() + EXPOSURE_MIN);
                }
            }
        });

        //button_stop = findViewById(R.id.btn_Stop);
        DispImageView = findViewById(R.id.DispImageView);
        button_play.setText("Play");
        button_play.setOnClickListener(view->DoPlay());
        updateCaptureButtonLabel();
        button_capture.setOnClickListener(view -> onPhotoButtonPressed());
        deletePhotoButton.setOnClickListener(view -> onDeletePhotoPressed());
        keepPhotoButton.setOnClickListener(view -> onKeepPhotoPressed());
        accumulationMinus.setOnClickListener(view -> changePreviewExposureStep(-1));
        accumulationPlus.setOnClickListener(view -> changePreviewExposureStep(1));
        averageMinus.setOnClickListener(view -> changePhotoAverageStep(-1));
        averagePlus.setOnClickListener(view -> changePhotoAverageStep(1));
        gainMinus.setOnClickListener(view -> changeDigitalGain(-DIGITAL_GAIN_STEP_TENTHS));
        gainPlus.setOnClickListener(view -> changeDigitalGain(DIGITAL_GAIN_STEP_TENTHS));
        zoomMinus.setOnClickListener(view -> changeZoom(-ZOOM_STEP_TENTHS));
        zoomPlus.setOnClickListener(view -> changeZoom(ZOOM_STEP_TENTHS));
        button_PCM.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wifination.naStartPlayAudio(8000, AudioFormat.ENCODING_PCM_16BIT);
            }
        });
        button_PCM_Stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wifination.naStopPlayAudio();
            }
        });




//        button.setOnClickListener(new View.OnClickListener() {
//            @Override
//            public void onClick(View v) {
//                if(!bPlaying)
//                {
//                    wifination.naSetRevBmp(true);
//                    wifination.naStartRead20000_20001();
//                    wifination.naInit("");
//                    wifination.naSetAdjGsensorData(false);
//                    wifination.naSetEnableRotate(false);
//                    wifination.naSetCircul(false);
//                    wifination.naSetSensor(false);
//                    wifination.naSetsquare(false);
//                }
//                else
//                {
//                    wifination.naStopRecord_All();
//                    wifination.naStop();
//                }
//                bPlaying = !bPlaying;
//                if(bPlaying)
//                {
//                    button.setText("Stop");
//                }
//                else
//                {
//                    button.setText("Play");
//                }
//            //    startActivity(new Intent(StartActivity.this, PlayActivity.class));
////                byte[]data = new byte[10];
////                data[0]='J';
////                data[1]='H';
////                data[2]='C';
////                data[3]='M';
////                data[4]='D';
////                data[5]=0x20;
////                data[6]=0x01;
////                data[7]=0x00;
////
////                wifination.naSentUdpData("192.168.29.1",20000,data,8);
//            }
//        });

        //wifination.naSetDebug(true);
//        EventBus.getDefault().register(this);

    }


    public void DoPlay()
    {
        if(!bPlaying)
        {

            //wifination.naStartRead20000_20001();

//            wifination.naSetGsensorRotaFillWhite(true);
            wifination.naInit("");
            wifination.naSetRevBmp(true);
            wifination.naSetbRotaHV(false);
            wifination.naSetEnableRotate(false);
            wifination.naRotation(90);
            wifination.naSetScale(zoomTenths / 10.0f);
            wifination.naGetStatus();
            wifination.naGetStatus();
            bPlaying = true;
//
//
//            wifination.naSetGsensorType(2);
//            wifination.naSetMirror(false);
//            //wifination.naSetAdjGsensorData(false);
//            wifination.naSetEnableRotate(true);
////            wifination.naSetCircul(true);
//            wifination.naSetSensor(true);
////            wifination.naSetsquare(true);
//            wifination.naSet3DDenoiser(false);
        }
        else
        {
            bPlaying = false;
            cancelPendingImageCombinations();
            wifination.naSetScale(1.0f);
            wifination.naStopRecord_All();
            wifination.naStop();
        }

        if(bPlaying)
        {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            button_play.setText("Stop");
        }
        else
        {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            button_play.setText("Play");
        }
        updateControlStates();
        updateCaptureButtonLabel();

    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.e("abc","onResume");
//        openHandler.removeCallbacksAndMessages(null);
//        openHandler.post(new Runnable() {
//            @Override
//            public void run() {
//                wifination.naStop();
//                openHandler1.removeCallbacksAndMessages(null);
//                openHandler1.postDelayed(new Runnable() {
//                    @Override
//                    public void run() {
//                        Log.e("abc","OpenCamera");
//                        wifination.naSetRevBmp(true);
//
//                        wifination.naInit("");
//                        wifination.naSetGsensorType(2);
//                        wifination.naSetCameraDataRota(180);
//                        wifination.naSetMirror(false);
//                        wifination.naSetSensor(true);
//                        wifination.naSetEnableRotate(true);
//                        wifination.naSetCircul(true);
//                        wifination.naSetsquare(true);
//                        wifination.naSet3DDenoiser(false);
//                    }
//                },150);
//            }
//        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        bPlaying = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        button_play.setText("Play");
        cancelPendingImageCombinations();
        updateControlStates();
        updateCaptureButtonLabel();
        wifination.naSetScale(1.0f);
        wifination.naStop();
        Log.e("abc","onPause");

    }

    @Override
    public void onBackPressed() {
        if (isReviewingPhoto) {
            if (!saveInProgress) {
                onDeletePhotoPressed();
            }
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != WRITE_STORAGE_REQUEST || !pendingKeepPhotoPermission) {
            return;
        }

        pendingKeepPhotoPermission = false;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (isReviewingPhoto && pendingReviewBitmap != null && !saveInProgress) {
                saveReviewedPhoto();
            }
        } else {
            Toast.makeText(this, R.string.storage_permission_required, Toast.LENGTH_SHORT).show();
        }
    }

    private void changePreviewExposureStep(int delta) {
        if (captureInProgress || isReviewingPhoto) {
            return;
        }

        int newIndex = FrameCombiner.clampDurationStepIndex(previewExposureStepIndex + delta);
        if (newIndex == previewExposureStepIndex) {
            return;
        }

        synchronized (frameProcessingLock) {
            previewExposureStepIndex = newIndex;
            accumulationFrames = 0;
            accumulationPixels = null;
            accumulationGeneration++;
        }
        updatePreviewExposureLabel();
        updateCaptureButtonLabel();
    }

    private void updatePreviewExposureLabel() {
        if (accumulationCountText != null) {
            long durationMs = FrameCombiner.durationForStepIndex(previewExposureStepIndex);
            accumulationCountText.setText(FrameCombiner.formatDurationShort(durationMs));
        }
    }

    private void changePhotoAverageStep(int delta) {
        if (captureInProgress || isReviewingPhoto) {
            return;
        }

        int newIndex = FrameCombiner.clampDurationStepIndex(photoAverageStepIndex + delta);
        if (newIndex == photoAverageStepIndex) {
            return;
        }

        photoAverageStepIndex = newIndex;
        updatePhotoAverageLabel();
        updateCaptureButtonLabel();
    }

    private void updatePhotoAverageLabel() {
        if (averageCountText != null) {
            long durationMs = FrameCombiner.durationForStepIndex(photoAverageStepIndex);
            averageCountText.setText(FrameCombiner.formatDurationShort(durationMs));
        }
    }

    private void changeDigitalGain(int change) {
        digitalGainTenths = Math.max(MIN_DIGITAL_GAIN_TENTHS,
                Math.min(MAX_DIGITAL_GAIN_TENTHS, digitalGainTenths + change));
        updateDigitalGainLabel();
    }

    private void updateDigitalGainLabel() {
        if (gainValue != null) {
            gainValue.setText(getString(R.string.digital_gain_value_format,
                    digitalGainTenths / 10.0f));
        }
    }

    private void changeZoom(int change) {
        zoomTenths = Math.max(MIN_ZOOM_TENTHS,
                Math.min(MAX_ZOOM_TENTHS, zoomTenths + change));
        updateZoomLabel();
        if (bPlaying) {
            wifination.naSetScale(zoomTenths / 10.0f);
        }
    }

    private void updateZoomLabel() {
        if (zoomValue != null) {
            zoomValue.setText(getString(R.string.zoom_value_format,
                    zoomTenths / 10.0f));
        }
    }

    private void updateControlStates() {
        boolean canAdjustDurations = !captureInProgress && !isReviewingPhoto;
        exposureSeekBar.setEnabled(bPlaying && !isReviewingPhoto);
        accumulationMinus.setEnabled(canAdjustDurations);
        accumulationPlus.setEnabled(canAdjustDurations);
        averageMinus.setEnabled(canAdjustDurations);
        averagePlus.setEnabled(canAdjustDurations);
        button_capture.setEnabled(bPlaying && !isReviewingPhoto && !saveInProgress);
    }

    private void updateCaptureButtonLabel() {
        if (captureInProgress) {
            long nowMs = SystemClock.elapsedRealtime();
            updateCaptureProgressLabel(nowMs - captureStartMs, captureTargetDurationMs);
            return;
        }

        long subMs = FrameCombiner.durationForStepIndex(previewExposureStepIndex);
        long avgMs = FrameCombiner.durationForStepIndex(photoAverageStepIndex);
        long effectiveMs = FrameCombiner.effectiveCaptureDurationMs(subMs, avgMs);
        if (effectiveMs > 0L) {
            button_capture.setText(getString(
                    R.string.expose_photo_button,
                    FrameCombiner.formatDurationShort(effectiveMs)));
        } else {
            button_capture.setText(R.string.take_photo);
        }
    }

    private void updateCaptureProgressLabel(long elapsedMs, long targetMs) {
        if (targetMs <= 0L) {
            button_capture.setText(R.string.processing_photo);
            return;
        }
        String progress = FrameCombiner.formatClockProgress(elapsedMs, targetMs);
        button_capture.setText(getString(R.string.finish_exposure_button, progress));
    }

    private void onPhotoButtonPressed() {
        if (isReviewingPhoto || saveInProgress) {
            return;
        }

        if (captureInProgress) {
            finishCaptureEarly();
            return;
        }

        if (!bPlaying) {
            return;
        }

        startExposureCapture();
    }

    private void startExposureCapture() {
        if (!bPlaying || captureInProgress || isReviewingPhoto) {
            return;
        }

        long subMs = FrameCombiner.durationForStepIndex(previewExposureStepIndex);
        long avgMs = FrameCombiner.durationForStepIndex(photoAverageStepIndex);
        long targetMs = FrameCombiner.effectiveCaptureDurationMs(subMs, avgMs);
        long nowMs = SystemClock.elapsedRealtime();

        synchronized (frameProcessingLock) {
            captureGeneration++;
            captureInProgress = true;
            captureActive = true;
            captureFinalizing = false;
            captureSubExposureMs = subMs;
            captureTargetDurationMs = targetMs;
            captureStartMs = nowMs;
            captureSubExposureStartMs = nowMs;
            lastCapturePreviewUpdateMs = 0L;
            captureSubExposureFrames = 0;
            captureSubExposurePixels = null;
            completedSubExposures = 0;
            averageRedSums = null;
            averageGreenSums = null;
            averageBlueSums = null;
            accumulationFrames = 0;
            accumulationPixels = null;
            accumulationGeneration++;
        }

        updateControlStates();
        if (targetMs <= 0L) {
            button_capture.setEnabled(false);
            button_capture.setText(R.string.processing_photo);
        } else {
            updateCaptureProgressLabel(0L, targetMs);
            mainHandler.removeCallbacks(captureTimerRunnable);
            mainHandler.postDelayed(captureTimerRunnable, CAPTURE_TIMER_TICK_MS);
            if (targetMs >= 2_000L) {
                Toast.makeText(
                        this,
                        getString(R.string.exposure_capture_started,
                                FrameCombiner.formatDurationShort(targetMs)),
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void finishCaptureEarly() {
        mainHandler.removeCallbacks(captureTimerRunnable);
        final int expectedGeneration;
        synchronized (frameProcessingLock) {
            if (!captureActive || captureFinalizing) {
                return;
            }
            captureFinalizing = true;
            expectedGeneration = captureGeneration;
        }

        button_capture.setEnabled(false);
        button_capture.setText(R.string.processing_photo);
        photoSaveExecutor.execute(() -> {
            CaptureResult result;
            synchronized (frameProcessingLock) {
                result = finalizeCaptureLocked(true, SystemClock.elapsedRealtime(), expectedGeneration);
            }
            if (result != null) {
                runOnUiThread(() -> onCaptureCompleted(result));
            }
        });
    }

    private void cancelPendingImageCombinations() {
        mainHandler.removeCallbacks(captureTimerRunnable);
        synchronized (frameProcessingLock) {
            accumulationFrames = 0;
            accumulationPixels = null;
            accumulationGeneration++;
            captureGeneration++;
            captureActive = false;
            captureFinalizing = false;
            captureInProgress = false;
            captureSubExposureFrames = 0;
            captureSubExposurePixels = null;
            completedSubExposures = 0;
            averageRedSums = null;
            averageGreenSums = null;
            averageBlueSums = null;
        }
    }

    private void ensureFrameBuffers(int width, int height) {
        if (width == frameWidth && height == frameHeight) {
            return;
        }

        frameWidth = width;
        frameHeight = height;
        frameBufferRows = Math.min(32, height);
        frameBuffer = new int[width * frameBufferRows];
        accumulationPixels = null;
        accumulationFrames = 0;
        captureSubExposurePixels = null;
        captureSubExposureFrames = 0;
        averageRedSums = null;
        averageGreenSums = null;
        averageBlueSums = null;
        completedSubExposures = 0;
    }

    private void ensureAverageSumBuffers(int pixelCount) {
        if (averageRedSums == null || averageRedSums.length != pixelCount) {
            averageRedSums = new int[pixelCount];
            averageGreenSums = new int[pixelCount];
            averageBlueSums = new int[pixelCount];
            completedSubExposures = 0;
        }
    }

    private boolean hasCapturedAnyFramesLocked() {
        return completedSubExposures > 0 || captureSubExposureFrames > 0;
    }

    private Bitmap buildLiveCapturePreviewLocked(int width, int height) {
        int pixelCount = width * height;
        int gainTenths = digitalGainTenths;
        if (completedSubExposures > 0 && averageRedSums != null) {
            int[] outPixels = new int[pixelCount];
            FrameCombiner.resolveAveragedPixels(
                    averageRedSums, averageGreenSums, averageBlueSums,
                    completedSubExposures, gainTenths, outPixels);
            Bitmap preview = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            preview.setPixels(outPixels, 0, width, 0, 0, width, height);
            return preview;
        }
        if (captureSubExposureFrames > 0 && captureSubExposurePixels != null) {
            int[] outPixels = new int[pixelCount];
            FrameCombiner.applyDigitalGainToBuffer(captureSubExposurePixels, gainTenths, outPixels);
            Bitmap preview = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            preview.setPixels(outPixels, 0, width, 0, 0, width, height);
            return preview;
        }
        return null;
    }

    private CaptureResult finalizeCaptureLocked(
            boolean forceEarlyFinish, long nowMs, int expectedGeneration) {
        if (!captureActive || captureGeneration != expectedGeneration) {
            return null;
        }

        long elapsedMs = Math.max(0L, nowMs - captureStartMs);
        if (!forceEarlyFinish && captureTargetDurationMs > 0L && elapsedMs < captureTargetDurationMs) {
            return null;
        }

        int pixelCount = frameWidth * frameHeight;
        if (captureSubExposureFrames > 0 && captureSubExposurePixels != null && pixelCount > 0
                && (captureSubExposureMs <= 0L
                    || (nowMs - captureSubExposureStartMs) >= captureSubExposureMs)) {
            ensureAverageSumBuffers(pixelCount);
            FrameCombiner.accumulateRgbSums(
                    captureSubExposurePixels, 0, pixelCount,
                    averageRedSums, averageGreenSums, averageBlueSums);
            completedSubExposures++;
            captureSubExposureFrames = 0;
            captureSubExposurePixels = null;
        }

        Bitmap resultBitmap = null;
        int gainTenths = digitalGainTenths;
        if (completedSubExposures > 0 && averageRedSums != null && pixelCount > 0) {
            int[] outPixels = new int[pixelCount];
            FrameCombiner.resolveAveragedPixels(
                    averageRedSums, averageGreenSums, averageBlueSums,
                    completedSubExposures, gainTenths, outPixels);
            resultBitmap = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888);
            resultBitmap.setPixels(outPixels, 0, frameWidth, 0, 0, frameWidth, frameHeight);
        } else if (captureSubExposureFrames > 0 && captureSubExposurePixels != null && pixelCount > 0) {
            int[] outPixels = new int[pixelCount];
            FrameCombiner.applyDigitalGainToBuffer(captureSubExposurePixels, gainTenths, outPixels);
            resultBitmap = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888);
            resultBitmap.setPixels(outPixels, 0, frameWidth, 0, 0, frameWidth, frameHeight);
        } else if (!forceEarlyFinish) {
            captureFinalizing = false;
            return null;
        }

        long reportedDurationMs = forceEarlyFinish
                ? elapsedMs
                : Math.max(captureTargetDurationMs, elapsedMs);
        int finishedGeneration = captureGeneration;
        captureActive = false;
        captureFinalizing = false;
        captureInProgress = false;
        captureSubExposurePixels = null;
        captureSubExposureFrames = 0;
        averageRedSums = null;
        averageGreenSums = null;
        averageBlueSums = null;
        completedSubExposures = 0;
        return new CaptureResult(resultBitmap, reportedDurationMs, finishedGeneration);
    }

    private void onCaptureCompleted(CaptureResult result) {
        if (isFinishing() || isDestroyed()) {
            return;
        }

        synchronized (frameProcessingLock) {
            if (result.generation != captureGeneration) {
                return;
            }
        }

        mainHandler.removeCallbacks(captureTimerRunnable);
        if (result.bitmap != null) {
            showPhotoReview(result.bitmap, result.elapsedMs);
        } else {
            updateControlStates();
            updateCaptureButtonLabel();
            Toast.makeText(this, R.string.no_frames_captured, Toast.LENGTH_SHORT).show();
        }
    }

    private void showPhotoReview(Bitmap bitmap, long exposureDurationMs) {
        reviewImageView.setImageDrawable(null);
        pendingReviewBitmap = bitmap;
        isReviewingPhoto = true;
        saveInProgress = false;

        if (exposureDurationMs >= 200L) {
            reviewTitleText.setText(getString(
                    R.string.photo_preview_duration_title,
                    FrameCombiner.formatDurationShort(exposureDurationMs)));
        } else {
            reviewTitleText.setText(R.string.photo_preview_title);
        }

        keepPhotoButton.setEnabled(true);
        deletePhotoButton.setEnabled(true);
        reviewImageView.setImageBitmap(bitmap);
        photoReviewOverlay.setVisibility(View.VISIBLE);
        updateControlStates();
        updateCaptureButtonLabel();
    }

    private void dismissPhotoReview() {
        pendingKeepPhotoPermission = false;
        saveInProgress = false;
        isReviewingPhoto = false;
        photoReviewOverlay.setVisibility(View.GONE);
        reviewImageView.setImageDrawable(null);
        pendingReviewBitmap = null;
        synchronized (frameProcessingLock) {
            accumulationFrames = 0;
            accumulationPixels = null;
            accumulationGeneration++;
        }
        updateControlStates();
        updateCaptureButtonLabel();
    }

    private void onDeletePhotoPressed() {
        if (!isReviewingPhoto || saveInProgress) {
            return;
        }

        dismissPhotoReview();
        Toast.makeText(this, R.string.photo_deleted, Toast.LENGTH_SHORT).show();
    }

    private void onKeepPhotoPressed() {
        if (!isReviewingPhoto || saveInProgress || pendingReviewBitmap == null) {
            return;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingKeepPhotoPermission = true;
            requestPermissions(
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    WRITE_STORAGE_REQUEST);
            return;
        }

        saveReviewedPhoto();
    }

    private void saveReviewedPhoto() {
        final Bitmap bitmapToSave = pendingReviewBitmap;
        if (bitmapToSave == null || saveInProgress) {
            return;
        }

        saveInProgress = true;
        keepPhotoButton.setEnabled(false);
        deletePhotoButton.setEnabled(false);
        updateControlStates();
        photoSaveExecutor.execute(() -> {
            boolean saved = writePhotoToGallery(bitmapToSave);
            finishReviewedPhotoSave(saved);
        });
    }

    @Subscriber(tag = "ReceiveBMP", mode = ThreadMode.POST)
    private void combinePreviewFrames(Bitmap frame) {
        if (!bPlaying || isReviewingPhoto || frame == null) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();
        Bitmap previewToDisplay = null;
        boolean directPreviewFrame = false;
        boolean isCapturePreview = false;
        int previewGeneration = 0;
        CaptureResult completedCapture = null;

        synchronized (frameProcessingLock) {
            if (!bPlaying || isReviewingPhoto) {
                return;
            }

            int width = frame.getWidth();
            int height = frame.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            ensureFrameBuffers(width, height);
            int pixelCount = width * height;

            if (captureActive && !captureFinalizing) {
                if (captureSubExposureMs <= 0L) {
                    ensureAverageSumBuffers(pixelCount);
                    for (int top = 0; top < height; top += frameBufferRows) {
                        int rows = Math.min(frameBufferRows, height - top);
                        frame.getPixels(frameBuffer, 0, width, 0, top, width, rows);
                        FrameCombiner.accumulateRgbSums(
                                frameBuffer, top * width, width * rows,
                                averageRedSums, averageGreenSums, averageBlueSums);
                    }
                    completedSubExposures++;
                } else {
                    if (captureSubExposurePixels == null) {
                        captureSubExposurePixels = new int[pixelCount];
                        captureSubExposureFrames = 0;
                    }

                    boolean firstFrame = captureSubExposureFrames == 0;
                    if (firstFrame && (nowMs - captureSubExposureStartMs) >= captureSubExposureMs) {
                        captureSubExposureStartMs = nowMs;
                    }
                    for (int top = 0; top < height; top += frameBufferRows) {
                        int rows = Math.min(frameBufferRows, height - top);
                        frame.getPixels(frameBuffer, 0, width, 0, top, width, rows);
                        int offset = top * width;
                        int chunkLength = width * rows;
                        if (firstFrame) {
                            System.arraycopy(frameBuffer, 0, captureSubExposurePixels, offset, chunkLength);
                        } else {
                            for (int i = 0; i < chunkLength; i++) {
                                int pixelIndex = offset + i;
                                captureSubExposurePixels[pixelIndex] = FrameCombiner.addWithSaturation(
                                        captureSubExposurePixels[pixelIndex], frameBuffer[i]);
                            }
                        }
                    }

                    captureSubExposureFrames++;
                    if ((nowMs - captureSubExposureStartMs) >= captureSubExposureMs) {
                        ensureAverageSumBuffers(pixelCount);
                        FrameCombiner.accumulateRgbSums(
                                captureSubExposurePixels, 0, pixelCount,
                                averageRedSums, averageGreenSums, averageBlueSums);
                        completedSubExposures++;
                        captureSubExposureFrames = 0;
                        captureSubExposureStartMs = nowMs;
                    }
                }

                if (captureTargetDurationMs <= 0L
                        || (nowMs - captureStartMs) >= captureTargetDurationMs) {
                    completedCapture = finalizeCaptureLocked(false, nowMs, captureGeneration);
                } else if ((nowMs - lastCapturePreviewUpdateMs) >= LIVE_PREVIEW_UPDATE_INTERVAL_MS) {
                    previewToDisplay = buildLiveCapturePreviewLocked(width, height);
                    if (previewToDisplay != null) {
                        lastCapturePreviewUpdateMs = nowMs;
                        previewGeneration = captureGeneration;
                        isCapturePreview = true;
                    }
                }
            } else if (!captureFinalizing) {
                long currentPreviewMs = FrameCombiner.durationForStepIndex(previewExposureStepIndex);
                int gainTenths = digitalGainTenths;
                if (currentPreviewMs <= 0L) {
                    accumulationFrames = 0;
                    accumulationPixels = null;
                    if (gainTenths <= 10) {
                        directPreviewFrame = true;
                        previewGeneration = accumulationGeneration;
                    } else {
                        int[] outPixels = new int[pixelCount];
                        for (int top = 0; top < height; top += frameBufferRows) {
                            int rows = Math.min(frameBufferRows, height - top);
                            frame.getPixels(frameBuffer, 0, width, 0, top, width, rows);
                            int offset = top * width;
                            int chunkLength = width * rows;
                            for (int i = 0; i < chunkLength; i++) {
                                outPixels[offset + i] =
                                        FrameCombiner.applyDigitalGain(frameBuffer[i], gainTenths);
                            }
                        }
                        previewToDisplay = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        previewToDisplay.setPixels(outPixels, 0, width, 0, 0, width, height);
                        previewGeneration = accumulationGeneration;
                    }
                } else {
                    if (accumulationPixels == null) {
                        accumulationPixels = new int[pixelCount];
                        accumulationFrames = 0;
                    }

                    boolean firstFrame = accumulationFrames == 0;
                    if (firstFrame) {
                        accumulationStartMs = nowMs;
                        lastPreviewUpdateMs = nowMs;
                    }
                    for (int top = 0; top < height; top += frameBufferRows) {
                        int rows = Math.min(frameBufferRows, height - top);
                        frame.getPixels(frameBuffer, 0, width, 0, top, width, rows);
                        int offset = top * width;
                        int chunkLength = width * rows;
                        if (firstFrame) {
                            System.arraycopy(frameBuffer, 0, accumulationPixels, offset, chunkLength);
                        } else {
                            for (int i = 0; i < chunkLength; i++) {
                                int pixelIndex = offset + i;
                                accumulationPixels[pixelIndex] = FrameCombiner.addWithSaturation(
                                        accumulationPixels[pixelIndex], frameBuffer[i]);
                            }
                        }
                    }

                    accumulationFrames++;
                    long elapsedPreviewMs = nowMs - accumulationStartMs;
                    boolean cycleComplete = elapsedPreviewMs >= currentPreviewMs;
                    boolean progressiveUpdate = currentPreviewMs >= 1_000L
                            && (nowMs - lastPreviewUpdateMs) >= LIVE_PREVIEW_UPDATE_INTERVAL_MS;
                    if (cycleComplete || progressiveUpdate) {
                        int[] outPixels = new int[pixelCount];
                        FrameCombiner.applyDigitalGainToBuffer(accumulationPixels, gainTenths, outPixels);
                        previewToDisplay = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        previewToDisplay.setPixels(outPixels, 0, width, 0, 0, width, height);
                        lastPreviewUpdateMs = nowMs;
                        previewGeneration = accumulationGeneration;
                        if (cycleComplete) {
                            accumulationFrames = 0;
                        }
                    }
                }
            }
        }

        if (directPreviewFrame) {
            final int generation = previewGeneration;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed() && bPlaying && !isReviewingPhoto
                        && !captureInProgress && accumulationGeneration == generation) {
                    DispImageView.setImageBitmap(frame);
                }
            });
        } else if (previewToDisplay != null) {
            final Bitmap preview = previewToDisplay;
            final int generation = previewGeneration;
            final boolean forCapture = isCapturePreview;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !bPlaying || isReviewingPhoto) {
                    return;
                }
                if (forCapture) {
                    if (captureInProgress && captureGeneration == generation) {
                        DispImageView.setImageBitmap(preview);
                    }
                } else if (!captureInProgress && accumulationGeneration == generation) {
                    DispImageView.setImageBitmap(preview);
                }
            });
        }

        if (completedCapture != null) {
            final CaptureResult result = completedCapture;
            runOnUiThread(() -> onCaptureCompleted(result));
        }
    }

    private boolean writePhotoToGallery(Bitmap bitmap) {
        Uri imageUri = null;
        String legacyPath = null;
        try {
            String fileName = "WifiCamera_" + System.currentTimeMillis() + ".jpg";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/WifiCamera");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
            } else {
                File directory = new File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "WifiCamera");
                if (!directory.exists() && !directory.mkdirs()) {
                    throw new IOException("Unable to create the Pictures/WifiCamera folder");
                }
                legacyPath = new File(directory, fileName).getAbsolutePath();
                values.put(MediaStore.Images.Media.DATA, legacyPath);
            }

            imageUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (imageUri == null) {
                throw new IOException("Unable to create a gallery entry for the captured photo");
            }

            OutputStream output = getContentResolver().openOutputStream(imageUri);
            if (output == null) {
                throw new IOException("Unable to open the captured photo for writing");
            }
            try (OutputStream stream = output) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                    throw new IOException("Unable to encode the captured photo");
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues publishValues = new ContentValues();
                publishValues.put(MediaStore.Images.Media.IS_PENDING, 0);
                if (getContentResolver().update(imageUri, publishValues, null, null) == 0) {
                    throw new IOException("Unable to publish the captured photo");
                }
            } else {
                MediaScannerConnection.scanFile(
                        this, new String[]{legacyPath}, new String[]{"image/jpeg"}, null);
            }
            return true;
        } catch (IOException | SecurityException e) {
            if (imageUri != null) {
                try {
                    getContentResolver().delete(imageUri, null, null);
                } catch (SecurityException cleanupException) {
                    Log.w(TAG, "Unable to remove incomplete photo", cleanupException);
                }
            }
            Log.e(TAG, "Unable to save captured photo", e);
            return false;
        }
    }

    private void finishReviewedPhotoSave(boolean saved) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            saveInProgress = false;
            if (saved) {
                dismissPhotoReview();
                Toast.makeText(this, R.string.photo_saved, Toast.LENGTH_SHORT).show();
            } else {
                keepPhotoButton.setEnabled(true);
                deletePhotoButton.setEnabled(true);
                updateControlStates();
                Toast.makeText(this, R.string.average_photo_save_failed, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Subscriber(tag = "GetDataFromWifi")
    private  void GetDataFromWifi(byte[] cmd)
    {
        if (cmd != null && cmd.length >= 3) {
                if(cmd[0]==0x20 && cmd[1]==0x01)
                {
                    Log.v("ABC","Get Resolution = "+cmd[2]);
                }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacks(captureTimerRunnable);
        if (reviewImageView != null) {
            reviewImageView.setImageDrawable(null);
        }
        pendingReviewBitmap = null;
        wifination.naStop();
        EventBus.getDefault().unregister(this);
        photoSaveExecutor.shutdown();
    }

    @Subscriber(tag = "onGetBattery")
    private void onGetBattery(Integer n)
    {
        Log.e(TAG,"battery = "+n);
    }

    @Subscriber(tag = "onSnapPhotoFinish")
    private void onSnapPhotoFinish(String fileName) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(this, R.string.photo_saved, Toast.LENGTH_SHORT).show();
            }
        });
    }

    //    @Subscriber(tag="Key_Pressed")
//    private  void key_Press(Integer nKeyA)
//    {
//        int nKye = nKeyA.intValue();
//        Log.e(TAG,"Key = "+nKye);
//    }
//
//    @Subscriber(tag = "SDStatus_Changed")
//    private void  _OnStatusChanged(int nStatus)
//    {
//        Log.e(TAG,"Status = "+nStatus);
//    }
//


    @Subscriber(tag = "onUpgradeStatus")
    private void onUpgradeStatus(Integer i)
    {
        Log.e(TAG," OTA status = "+i);
    }

    @Subscriber(tag = "onUpgradePercent")
    private void onUpgradePercent(Integer i)
    {
        Log.e(TAG," OTA = "+i);
    }
}
