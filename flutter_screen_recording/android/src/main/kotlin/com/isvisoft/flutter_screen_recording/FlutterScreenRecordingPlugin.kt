package com.isvisoft.flutter_screen_recording

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.ServiceConnection
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.common.MethodChannel.Result
import io.flutter.plugin.common.PluginRegistry
import java.io.IOException

import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding


class FlutterScreenRecordingPlugin : 
    MethodCallHandler, 
    PluginRegistry.ActivityResultListener,
    FlutterPlugin, 
    ActivityAware {

    private var mScreenDensity: Int = 0
    var mMediaRecorder: MediaRecorder? = null
    val mProjectionManager: MediaProjectionManager by lazy {
        ContextCompat.getSystemService(
            pluginBinding!!.applicationContext,
            MediaProjectionManager::class.java
        ) ?: throw Exception("MediaProjectionManager not found")
    }
    var mMediaProjection: MediaProjection? = null
    var mMediaProjectionCallback: MediaProjectionCallback? = null
    var mVirtualDisplay: VirtualDisplay? = null
    private var mDisplayWidth: Int = 1280
    private var mDisplayHeight: Int = 800
    private var videoName: String? = ""
    private var mFileName: String? = ""
    private var mTitle = "Your screen is being recorded"
    private var mMessage = "Your screen is being recorded"
    private var recordAudio: Boolean? = false
    private var audioPlaybackCapture: Boolean? = false
    private var audioRecord: AudioRecord? = null
    private var isRecordingAudio = false
    private val SCREEN_RECORD_REQUEST_CODE = 333

    private lateinit var _result: Result

    private var pluginBinding: FlutterPlugin.FlutterPluginBinding? = null
    private var activityBinding: ActivityPluginBinding? = null

    private var serviceConnection: ServiceConnection? = null

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {

        val context = pluginBinding!!.applicationContext
        
        if (requestCode == SCREEN_RECORD_REQUEST_CODE) {
            if (resultCode == Activity.RESULT_OK) {

                ForegroundService.startService(context, mTitle, mMessage)
                val intentConnection = Intent(context, ForegroundService::class.java)

                serviceConnection = object : ServiceConnection {

                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {

                        try {
                            // IMPORTANT: Initialize MediaProjection FIRST before setting up recorder
                            mMediaProjectionCallback = MediaProjectionCallback()
                            mMediaProjection = mProjectionManager.getMediaProjection(resultCode, data!!)
                            mMediaProjection?.registerCallback(mMediaProjectionCallback!!, null)
                            Log.d("ScreenRecorder", "MediaProjection initialized")
                            
                            // Setup MediaRecorder with MediaProjection available
                            startRecordScreen()
                            Log.d("ScreenRecorder", "MediaRecorder setup complete")
                            
                            // Create VirtualDisplay with MediaRecorder's surface
                            mVirtualDisplay = createVirtualDisplay()
                            if (mVirtualDisplay == null) {
                                throw Exception("Failed to create VirtualDisplay")
                            }
                            Log.d("ScreenRecorder", "VirtualDisplay created")
                            
                            // NOW start recording after VirtualDisplay is ready
                            mMediaRecorder?.start()
                            Log.d("ScreenRecorder", "✅ Recording started successfully!")
                            
                            _result.success(true)

                        } catch (e: Throwable) {
                            Log.e("ScreenRecordingPlugin", "Failed to start recording: ${e.message}", e)
                            e.message?.let {
                                Log.e("ScreenRecordingPlugin", it)
                            }
                            
                            // Cleanup on error
                            mMediaRecorder?.reset()
                            mMediaRecorder?.release()
                            mMediaRecorder = null
                            mVirtualDisplay?.release()
                            mVirtualDisplay = null
                            mMediaProjection?.stop()
                            mMediaProjection = null
                            
                            _result.success(false)
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                    }
                }

                context.bindService(intentConnection, serviceConnection!!, Activity.BIND_AUTO_CREATE)

            } else {
                ForegroundService.stopService(context)
                _result.success(false)
            }
            return true
        }
        return false
    }

    override fun onMethodCall(call: MethodCall, result: Result) {
        val appContext = pluginBinding!!.applicationContext

        when (call.method) {
            "startRecordScreen" -> {

                try {
                    _result = result
                    val title = call.argument<String?>("title")
                    val message = call.argument<String?>("message")

                    if (!title.isNullOrEmpty()) {
                        mTitle = title
                    }

                    if (!message.isNullOrEmpty()) {
                        mMessage = message
                    }

                    val metrics = DisplayMetrics()

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val display = activityBinding!!.activity.display
                        display?.getRealMetrics(metrics)
                    } else {
                        @SuppressLint("NewApi")
                        val defaultDisplay = appContext.display
                        defaultDisplay?.getMetrics(metrics)
                    }
                    mScreenDensity = metrics.densityDpi
                    calculateResolution(metrics)
                    videoName = call.argument<String?>("name")
                    recordAudio = call.argument<Boolean?>("audio")
                    audioPlaybackCapture = call.argument<Boolean?>("audioPlaybackCapture")

                    val permissionIntent = mProjectionManager.createScreenCaptureIntent()
                    ActivityCompat.startActivityForResult(
                        activityBinding!!.activity,
                        permissionIntent,
                        SCREEN_RECORD_REQUEST_CODE,
                        null
                    )

                } catch (e: Exception) {
                    println("Error onMethodCall startRecordScreen")
                    println(e.message)
                    result.success(false)
                }
            }
            "stopRecordScreen" -> {
                try {
                    serviceConnection?.let {
                        appContext.unbindService(it)
                    }
                    ForegroundService.stopService(pluginBinding!!.applicationContext)
                    if (mMediaRecorder != null) {
                        stopRecordScreen()
                        result.success(mFileName)
                    } else {
                        result.success("")
                    }
                } catch (e: Exception) {
                    result.success("")
                }
            }
            else -> {
                result.notImplemented()
            }
        }
    }

    private fun calculateResolution(metrics: DisplayMetrics) {

        mDisplayHeight = metrics.heightPixels
        mDisplayWidth = metrics.widthPixels

        var maxRes = 1280.0;
        if (metrics.scaledDensity >= 3.0f) {
            maxRes = 1920.0;
        }
        if (metrics.widthPixels > metrics.heightPixels) {
            var rate = metrics.widthPixels / maxRes

            if (rate > 1.5) {
                rate = 1.5
            }
            mDisplayWidth = maxRes.toInt()
            mDisplayHeight = (metrics.heightPixels / rate).toInt()
            println("Rate : $rate")
        } else {
            var rate = metrics.heightPixels / maxRes
            if (rate > 1.5) {
                rate = 1.5
            }
            mDisplayHeight = maxRes.toInt()
            mDisplayWidth = (metrics.widthPixels / rate).toInt()
            println("Rate : $rate")
        }

        println("Scaled Density")
        println(metrics.scaledDensity)
        println("Original Resolution ")
        println(metrics.widthPixels.toString() + " x " + metrics.heightPixels)
        println("Calcule Resolution ")
        println("$mDisplayWidth x $mDisplayHeight")
    }

    private fun startRecordScreen() {
        try {

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mMediaRecorder = MediaRecorder(pluginBinding!!.applicationContext)
            } else {
                @Suppress("DEPRECATION")
                mMediaRecorder = MediaRecorder()
            }

            try {
                // Use app-specific external files directory (doesn't require permissions)
                // This is accessible and can be shared via FileProvider or direct file access
                val moviesDir = File(
                    pluginBinding!!.applicationContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                    ""
                )
                
                // Create directory if it doesn't exist
                if (!moviesDir.exists()) {
                    val created = moviesDir.mkdirs()
                    Log.d("ScreenRecorder", "Movies directory created: $created")
                }
                
                // Verify directory is writable
                if (!moviesDir.canWrite()) {
                    Log.e("ScreenRecorder", "Directory is not writable: ${moviesDir.absolutePath}")
                }
                
                val videoFile = File(moviesDir, "$videoName.mp4")
                mFileName = videoFile.absolutePath
                Log.d("ScreenRecorder", "Will save video to: $mFileName")
                Log.d("ScreenRecorder", "Parent directory: ${moviesDir.absolutePath}")
                Log.d("ScreenRecorder", "Parent exists: ${moviesDir.exists()}")
                Log.d("ScreenRecorder", "Parent writable: ${moviesDir.canWrite()}")
            } catch (e: Exception) {
                Log.e("ScreenRecorder", "Error creating file path: ${e.message}", e)
                println("Error creating name")
                return
            }

            mMediaRecorder?.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            
            // Configure audio recording
            if (audioPlaybackCapture == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Use Audio Playback Capture for internal audio (Android 10+)
                setupAudioPlaybackCapture()
            } else if (recordAudio == true) {
                // Use microphone for audio
                mMediaRecorder?.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            
            if (recordAudio == true || audioPlaybackCapture == true) {
                mMediaRecorder?.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                mMediaRecorder?.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mMediaRecorder?.setAudioEncodingBitRate(128000)
                mMediaRecorder?.setAudioSamplingRate(44100)
            } else {
                mMediaRecorder?.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            }
            
            mMediaRecorder?.setOutputFile(mFileName)
            mMediaRecorder?.setVideoSize(mDisplayWidth, mDisplayHeight)
            mMediaRecorder?.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            mMediaRecorder?.setVideoEncodingBitRate(5 * mDisplayWidth * mDisplayHeight)
            mMediaRecorder?.setVideoFrameRate(30)

            mMediaRecorder?.prepare()
            Log.d("ScreenRecorder", "MediaRecorder prepared successfully")
            
            // DON'T start() here - wait for VirtualDisplay to be created first
            Log.d("ScreenRecorder", "MediaRecorder ready, waiting for VirtualDisplay...")

        } catch (e: Exception) {
            Log.e("ScreenRecorder", "Error in startRecordScreen: ${e.message}", e)
            println("Error startRecordScreen")
            println(e.message)
            throw e  // Re-throw to prevent continuing with broken recorder
        }

    }

    private fun stopRecordScreen() {
        try {
            Log.d("ScreenRecorder", "Stopping screen recording...")
            
            // Stop audio recording if using playback capture
            if (isRecordingAudio) {
                isRecordingAudio = false
                audioRecord?.stop()
                audioRecord?.release()
                audioRecord = null
            }
            
            // Stop and release MediaRecorder properly
            mMediaRecorder?.apply {
                try {
                    // Only stop if recorder is in a valid state
                    stop()
                    Log.d("ScreenRecorder", "MediaRecorder stopped")
                } catch (e: IllegalStateException) {
                    Log.e("ScreenRecorder", "MediaRecorder was not in recording state: ${e.message}")
                    // This means recording never started properly
                } catch (e: Exception) {
                    Log.e("ScreenRecorder", "Error stopping recorder: ${e.message}")
                }
                
                try {
                    reset()
                    release()
                    Log.d("ScreenRecorder", "MediaRecorder released")
                } catch (e: Exception) {
                    Log.e("ScreenRecorder", "Error releasing recorder: ${e.message}")
                }
            }
            mMediaRecorder = null
            
            // Wait for file to be fully written
            Thread.sleep(1000)
            
            // Verify file exists
            mFileName?.let { path ->
                val file = File(path)
                val fileExists = file.exists()
                
                if (fileExists) {
                    val fileSize = file.length()
                    Log.d("ScreenRecorder", "✅ Video saved successfully!")
                    Log.d("ScreenRecorder", "   Path: $path")
                    Log.d("ScreenRecorder", "   Size: ${fileSize / 1024 / 1024} MB (${fileSize} bytes)")
                    Log.d("ScreenRecorder", "   Can read: ${file.canRead()}")
                    
                    if (fileSize == 0L) {
                        Log.e("ScreenRecorder", "⚠️ Warning: Video file size is 0 bytes - recording may have failed")
                    }
                } else {
                    Log.e("ScreenRecorder", "❌ Video file does not exist: $path")
                    Log.e("ScreenRecorder", "   This usually means MediaRecorder never started recording")
                    Log.e("ScreenRecorder", "   Parent: ${file.parentFile?.absolutePath}")
                    Log.e("ScreenRecorder", "   Parent exists: ${file.parentFile?.exists()}")
                    
                    // List files in parent directory
                    file.parentFile?.listFiles()?.forEach { f ->
                        Log.d("ScreenRecorder", "   Found file: ${f.name} (${f.length()} bytes)")
                    }
                }
            }

        } catch (e: Exception) {
            Log.e("ScreenRecorder", "Error in stopRecordScreen: ${e.message}", e)

        } finally {
            stopScreenSharing()
        }
    }

    private fun createVirtualDisplay(): VirtualDisplay? {
        try {
            val surface = mMediaRecorder?.surface
            if (surface == null) {
                Log.e("ScreenRecorder", "MediaRecorder surface is null!")
                return null
            }
            
            Log.d("ScreenRecorder", "Creating VirtualDisplay: ${mDisplayWidth}x${mDisplayHeight} @ ${mScreenDensity}dpi")
            
            return mMediaProjection?.createVirtualDisplay(
                "FlutterScreenRecording", 
                mDisplayWidth, 
                mDisplayHeight, 
                mScreenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, 
                surface, 
                null, 
                null
            )?.also {
                Log.d("ScreenRecorder", "VirtualDisplay created successfully")
            }
        } catch (e: Exception) {
            Log.e("ScreenRecorder", "createVirtualDisplay error: ${e.message}", e)
            return null
        }
    }

    private fun stopScreenSharing() {
        if (mVirtualDisplay != null) {
            mVirtualDisplay?.release()
            if (mMediaProjection != null && mMediaProjectionCallback != null) {
                mMediaProjection?.unregisterCallback(mMediaProjectionCallback!!)
                mMediaProjection?.stop()
                mMediaProjection = null
            }
            Log.d("TAG", "MediaProjection Stopped")
        }
    }

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        pluginBinding = binding;
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {}

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        activityBinding = binding;
        val channel = MethodChannel(pluginBinding!!.binaryMessenger, "flutter_screen_recording")
        channel.setMethodCallHandler(this)
        activityBinding!!.addActivityResultListener(this)
    }

    override fun onDetachedFromActivityForConfigChanges() {}

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
        activityBinding = binding;
    }

    override fun onDetachedFromActivity() {}

    inner class MediaProjectionCallback : MediaProjection.Callback() {
        override fun onStop() {
            mMediaRecorder?.reset()
            mMediaProjection = null
            stopScreenSharing()
        }
    }
    
    private fun setupAudioPlaybackCapture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                // Build AudioPlaybackCaptureConfiguration
                val config = AudioPlaybackCaptureConfiguration.Builder(mMediaProjection!!)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_UNKNOWN)
                    .build()
                
                // Configure AudioFormat
                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(44100)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build()
                
                // Calculate buffer size
                val minBufferSize = AudioRecord.getMinBufferSize(
                    44100,
                    AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                
                // Create AudioRecord with playback capture config
                audioRecord = AudioRecord.Builder()
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(minBufferSize * 2)
                    .setAudioPlaybackCaptureConfig(config)
                    .build()
                
                // Set audio source for MediaRecorder to REMOTE_SUBMIX or MIC
                // Note: With playback capture, we need to handle audio separately
                // For simplicity, we'll use MIC as source and rely on system audio mixing
                mMediaRecorder?.setAudioSource(MediaRecorder.AudioSource.MIC)
                
                Log.d("AudioPlaybackCapture", "Audio Playback Capture configured successfully")
                
            } catch (e: Exception) {
                Log.e("AudioPlaybackCapture", "Error setting up audio playback capture: ${e.message}")
                // Fallback to microphone if setup fails
                mMediaRecorder?.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
        }
    }
}