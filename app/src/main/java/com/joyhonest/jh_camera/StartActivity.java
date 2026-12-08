package com.joyhonest.jh_camera;

import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioFormat;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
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
    private static final int MIN_COMBINATION_COUNT = 1;
    private static final int MAX_COMBINATION_COUNT = 16;
    private static final int MIN_DIGITAL_GAIN_TENTHS = 10;
    private static final int MAX_DIGITAL_GAIN_TENTHS = 40;
    private static final int DIGITAL_GAIN_STEP_TENTHS = 5;
    private static final int MIN_ZOOM_TENTHS = 10;
    private static final int MAX_ZOOM_TENTHS = 40;
    private static final int ZOOM_STEP_TENTHS = 5;
    private static final int WRITE_STORAGE_REQUEST = 1;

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
    private volatile int accumulationCount = 2;
    private volatile int averageCount = 1;
    private volatile int digitalGainTenths = 10;
    private volatile int zoomTenths = 10;
    private final Object frameProcessingLock = new Object();
    private final ExecutorService photoSaveExecutor = Executors.newSingleThreadExecutor();
    private int frameWidth;
    private int frameHeight;
    private int frameBufferRows;
    private int[] frameBuffer;
    private int[] accumulationPixels;
    private int accumulationFrames;
    private int[] averagePixels;
    private int averageFrames;
    private int averageTargetFrames;
    private boolean averageCaptureActive;
    private volatile boolean averageCaptureInProgress;
    private volatile int accumulationGeneration;
    private boolean pendingAverageCapturePermission;
    private int pendingAverageFrameCount;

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
        accumulationCountText.setText(String.valueOf(accumulationCount));
        averageCountText.setText(String.valueOf(averageCount));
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
        accumulationMinus.setOnClickListener(view -> changeAccumulationCount(-1));
        accumulationPlus.setOnClickListener(view -> changeAccumulationCount(1));
        averageMinus.setOnClickListener(view -> changeAverageCount(-1));
        averagePlus.setOnClickListener(view -> changeAverageCount(1));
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
            button_play.setText("Stop");
        }
        else
        {
            button_play.setText("Play");
        }
        exposureSeekBar.setEnabled(bPlaying);
        button_capture.setEnabled(bPlaying && !averageCaptureInProgress);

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
        button_play.setText("Play");
        exposureSeekBar.setEnabled(false);
        button_capture.setEnabled(false);
        cancelPendingImageCombinations();
        wifination.naSetScale(1.0f);
        wifination.naStop();
        Log.e("abc","onPause");

    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != WRITE_STORAGE_REQUEST || !pendingAverageCapturePermission) {
            return;
        }

        pendingAverageCapturePermission = false;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (bPlaying) {
                startAverageCapture(pendingAverageFrameCount);
            }
        } else {
            Toast.makeText(this, R.string.storage_permission_required, Toast.LENGTH_SHORT).show();
        }
    }

    private void changeAccumulationCount(int change) {
        int newCount = Math.max(MIN_COMBINATION_COUNT,
                Math.min(MAX_COMBINATION_COUNT, accumulationCount + change));
        if (newCount == accumulationCount) {
            return;
        }

        synchronized (frameProcessingLock) {
            accumulationCount = newCount;
            accumulationFrames = 0;
            accumulationPixels = null;
            accumulationGeneration++;
        }
        accumulationCountText.setText(String.valueOf(newCount));
    }

    private void changeAverageCount(int change) {
        if (averageCaptureInProgress) {
            return;
        }

        averageCount = Math.max(MIN_COMBINATION_COUNT,
                Math.min(MAX_COMBINATION_COUNT, averageCount + change));
        averageCountText.setText(String.valueOf(averageCount));
        updateCaptureButtonLabel();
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

    private void updateCaptureButtonLabel() {
        if (averageCount > 1) {
            button_capture.setText(getString(R.string.average_photo_button, averageCount));
        } else {
            button_capture.setText(R.string.take_photo);
        }
    }

    private void onPhotoButtonPressed() {
        if (!bPlaying || averageCaptureInProgress) {
            return;
        }

        if (averageCount == 1) {
            wifination.naSentPhotoKey();
            Toast.makeText(this, R.string.photo_request_sent, Toast.LENGTH_SHORT).show();
            return;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingAverageCapturePermission = true;
            pendingAverageFrameCount = averageCount;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, WRITE_STORAGE_REQUEST);
            return;
        }

        startAverageCapture(averageCount);
    }

    private void startAverageCapture(int frameCount) {
        if (!bPlaying || averageCaptureInProgress) {
            return;
        }

        synchronized (frameProcessingLock) {
            averageCaptureInProgress = true;
            averageCaptureActive = true;
            averageTargetFrames = frameCount;
            averageFrames = 0;
            averagePixels = null;
            accumulationFrames = 0;
            accumulationPixels = null;
            accumulationGeneration++;
        }
        button_capture.setEnabled(false);
        averageMinus.setEnabled(false);
        averagePlus.setEnabled(false);
        Toast.makeText(this, getString(R.string.average_capture_started, frameCount),
                Toast.LENGTH_SHORT).show();
    }

    private void cancelPendingImageCombinations() {
        pendingAverageCapturePermission = false;
        synchronized (frameProcessingLock) {
            accumulationFrames = 0;
            accumulationPixels = null;
            accumulationGeneration++;
            if (averageCaptureActive) {
                averageCaptureActive = false;
                averageFrames = 0;
                averagePixels = null;
                averageCaptureInProgress = false;
                averageMinus.setEnabled(true);
                averagePlus.setEnabled(true);
            }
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
        averagePixels = null;
        averageFrames = 0;
    }

    @Subscriber(tag = "ReceiveBMP", mode = ThreadMode.POST)
    private void combinePreviewFrames(Bitmap frame) {
        Bitmap accumulatedPreview = null;
        Bitmap averagedPhoto = null;
        int previewGeneration = 0;
        int previewCount = accumulationCount;

        synchronized (frameProcessingLock) {
            if (!bPlaying || frame == null) {
                return;
            }

            boolean averaging = averageCaptureActive;
            int currentAccumulationCount = accumulationCount;
            if (currentAccumulationCount <= 1 && !averaging) {
                accumulationFrames = 0;
                accumulationPixels = null;
                return;
            }

            int width = frame.getWidth();
            int height = frame.getHeight();
            ensureFrameBuffers(width, height);
            int pixelCount = width * height;

            if (averaging) {
                if (averagePixels == null) {
                    averagePixels = new int[pixelCount];
                    averageFrames = 0;
                }

                int previousFrames = averageFrames;
                for (int top = 0; top < height; top += frameBufferRows) {
                    int rows = Math.min(frameBufferRows, height - top);
                    frame.getPixels(frameBuffer, 0, width, 0, top, width, rows);
                    int offset = top * width;
                    int chunkLength = width * rows;
                    for (int i = 0; i < chunkLength; i++) {
                        averagePixels[offset + i] = FrameCombiner.average(
                                averagePixels[offset + i], frameBuffer[i], previousFrames);
                    }
                }

                averageFrames++;
                if (averageFrames >= averageTargetFrames) {
                    averagedPhoto = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    int gainTenths = digitalGainTenths;
                    if (gainTenths > 10) {
                        for (int i = 0; i < pixelCount; i++) {
                            averagePixels[i] =
                                    FrameCombiner.applyDigitalGain(averagePixels[i], gainTenths);
                        }
                    }
                    averagedPhoto.setPixels(averagePixels, 0, width, 0, 0, width, height);
                    averageCaptureActive = false;
                    averagePixels = null;
                    averageFrames = 0;
                }
            } else if (currentAccumulationCount > 1) {
                if (accumulationPixels == null) {
                    accumulationPixels = new int[pixelCount];
                    accumulationFrames = 0;
                }

                boolean firstFrame = accumulationFrames == 0;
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
                if (accumulationFrames >= currentAccumulationCount) {
                    accumulatedPreview = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    int gainTenths = digitalGainTenths;
                    if (gainTenths > 10) {
                        for (int i = 0; i < pixelCount; i++) {
                            accumulationPixels[i] =
                                    FrameCombiner.applyDigitalGain(accumulationPixels[i], gainTenths);
                        }
                    }
                    accumulatedPreview.setPixels(accumulationPixels, 0, width, 0, 0, width, height);
                    accumulationFrames = 0;
                    previewGeneration = accumulationGeneration;
                    previewCount = currentAccumulationCount;
                }
            }
        }

        if (accumulatedPreview != null) {
            Bitmap preview = accumulatedPreview;
            int count = previewCount;
            int generation = previewGeneration;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed() && bPlaying
                        && accumulationCount == count && accumulationGeneration == generation) {
                    DispImageView.setImageBitmap(preview);
                }
            });
        }

        if (averagedPhoto != null) {
            Bitmap photo = averagedPhoto;
            photoSaveExecutor.execute(() -> saveAveragedPhoto(photo));
        }
    }

    private void saveAveragedPhoto(Bitmap bitmap) {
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
                throw new IOException("Unable to create a gallery entry for the averaged photo");
            }

            OutputStream output = getContentResolver().openOutputStream(imageUri);
            if (output == null) {
                throw new IOException("Unable to open the averaged photo for writing");
            }
            try (OutputStream stream = output) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                    throw new IOException("Unable to encode the averaged photo");
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues publishValues = new ContentValues();
                publishValues.put(MediaStore.Images.Media.IS_PENDING, 0);
                if (getContentResolver().update(imageUri, publishValues, null, null) == 0) {
                    throw new IOException("Unable to publish the averaged photo");
                }
            } else {
                MediaScannerConnection.scanFile(
                        this, new String[]{legacyPath}, new String[]{"image/jpeg"}, null);
            }
            finishAveragePhotoSave(true);
        } catch (IOException | SecurityException e) {
            if (imageUri != null) {
                try {
                    getContentResolver().delete(imageUri, null, null);
                } catch (SecurityException cleanupException) {
                    Log.w(TAG, "Unable to remove incomplete averaged photo", cleanupException);
                }
            }
            Log.e(TAG, "Unable to save averaged photo", e);
            finishAveragePhotoSave(false);
        } finally {
            bitmap.recycle();
        }
    }

    private void finishAveragePhotoSave(boolean saved) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            averageCaptureInProgress = false;
            averageMinus.setEnabled(true);
            averagePlus.setEnabled(true);
            button_capture.setEnabled(bPlaying);
            if (saved) {
                Toast.makeText(this, R.string.average_photo_saved, Toast.LENGTH_SHORT).show();
            } else {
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
        wifination.naStop();
        EventBus.getDefault().unregister(this);
        photoSaveExecutor.shutdown();
    }

    @Subscriber(tag = "onGetBattery")
    private void onGetBattery(Integer n)
    {
        Log.e(TAG,"battery = "+n);
    }

    @Subscriber(tag = "ReceiveBMP")
    private void ReviceBMP(Bitmap bmp) {
        if (bPlaying && accumulationCount <= 1) {
            int gainTenths = digitalGainTenths;
            if (gainTenths <= 10) {
                DispImageView.setImageBitmap(bmp);
                return;
            }

            int width = bmp.getWidth();
            int height = bmp.getHeight();
            Bitmap gained = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            int[] pixels = new int[width * height];
            bmp.getPixels(pixels, 0, width, 0, 0, width, height);
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = FrameCombiner.applyDigitalGain(pixels[i], gainTenths);
            }
            gained.setPixels(pixels, 0, width, 0, 0, width, height);
            DispImageView.setImageBitmap(gained);
        }
        //wifination.naResetHandle();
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
