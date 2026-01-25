package com.isvisoft.flutter_screen_recording

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.ServiceConnection
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.provider.MediaStore
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.common.MethodChannel.Result
import io.flutter.plugin.common.PluginRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class FlutterScreenRecordingPlugin : 
    MethodCallHandler, 
    PluginRegistry.ActivityResultListener,
    FlutterPlugin, 
    ActivityAware {

    companion object {
        private const val TAG = "ScreenRecorder"
        private const val SCREEN_RECORD_REQUEST_CODE = 333
        
        // Video config
        private const val VIDEO_MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val VIDEO_FRAME_RATE = 30
        private const val VIDEO_I_FRAME_INTERVAL = 1
        
        // Audio config
        private const val AUDIO_MIME_TYPE = MediaFormat.MIMETYPE_AUDIO_AAC
        private const val AUDIO_SAMPLE_RATE = 44100
        private const val AUDIO_CHANNEL_COUNT = 2
        private const val AUDIO_BIT_RATE = 128000
    }

    private var mScreenDensity: Int = 0
    private var mDisplayWidth: Int = 1280
    private var mDisplayHeight: Int = 800
    private var videoName: String? = ""
    private var mFileName: String? = ""
    private var mTitle = "Your screen is being recorded"
    private var mMessage = "Your screen is being recorded"
    private var recordAudio: Boolean = false
    private var captureInternalAudio: Boolean = false
    
    // MediaProjection
    val mProjectionManager: MediaProjectionManager by lazy {
        ContextCompat.getSystemService(
            pluginBinding!!.applicationContext,
            MediaProjectionManager::class.java
        ) ?: throw Exception("MediaProjectionManager not found")
    }
    var mMediaProjection: MediaProjection? = null
    var mMediaProjectionCallback: MediaProjectionCallback? = null
    var mVirtualDisplay: VirtualDisplay? = null
    
    // For simple recording (video only or video + mic)
    var mMediaRecorder: MediaRecorder? = null
    
    // For internal audio capture (Android 10+)
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var mediaMuxer: MediaMuxer? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = AtomicBoolean(false)
    private var isRecording = AtomicBoolean(false)
    private var inputSurface: Surface? = null
    
    private var videoEncoderThread: HandlerThread? = null
    private var audioEncoderThread: HandlerThread? = null
    private var audioRecordThread: Thread? = null
    private var videoHandler: Handler? = null
    private var audioHandler: Handler? = null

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
                            mMediaProjectionCallback = MediaProjectionCallback()
                            mMediaProjection = mProjectionManager.getMediaProjection(resultCode, data!!)
                            mMediaProjection?.registerCallback(mMediaProjectionCallback!!, null)
                            Log.d(TAG, "MediaProjection initialized")
                            
                            if (captureInternalAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                // Use MediaCodec + AudioRecord + MediaMuxer for internal audio
                                startRecordingWithInternalAudio()
                            } else {
                                // Use simple MediaRecorder
                                startRecordingWithMediaRecorder()
                            }
                            
                            _result.success(true)
                        } catch (e: Throwable) {
                            Log.e(TAG, "Failed to start recording: ${e.message}", e)
                            cleanup()
                            _result.success(false)
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {}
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
                    
                    call.argument<String?>("title")?.let { if (it.isNotEmpty()) mTitle = it }
                    call.argument<String?>("message")?.let { if (it.isNotEmpty()) mMessage = it }

                    val metrics = DisplayMetrics()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        activityBinding!!.activity.display?.getRealMetrics(metrics)
                    } else {
                        @Suppress("DEPRECATION")
                        activityBinding!!.activity.windowManager.defaultDisplay.getMetrics(metrics)
                    }
                    
                    mScreenDensity = metrics.densityDpi
                    calculateResolution(metrics)
                    
                    videoName = call.argument<String?>("name")
                    recordAudio = call.argument<Boolean?>("audio") ?: false
                    captureInternalAudio = call.argument<Boolean?>("audioPlaybackCapture") ?: false
                    
                    Log.d(TAG, "Starting recording: audio=$recordAudio, internalAudio=$captureInternalAudio")

                    val permissionIntent = mProjectionManager.createScreenCaptureIntent()
                    ActivityCompat.startActivityForResult(
                        activityBinding!!.activity,
                        permissionIntent,
                        SCREEN_RECORD_REQUEST_CODE,
                        null
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Error starting screen record: ${e.message}", e)
                    result.success(false)
                }
            }
            "stopRecordScreen" -> {
                try {
                    serviceConnection?.let { appContext.unbindService(it) }
                    ForegroundService.stopService(appContext)
                    
                    if (captureInternalAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        stopRecordingWithInternalAudio()
                    } else {
                        stopRecordingWithMediaRecorder()
                    }
                    
                    result.success(mFileName)
                } catch (e: Exception) {
                    Log.e(TAG, "Error stopping recording: ${e.message}", e)
                    result.success("")
                }
            }
            else -> result.notImplemented()
        }
    }

    private fun calculateResolution(metrics: DisplayMetrics) {
        mDisplayHeight = metrics.heightPixels
        mDisplayWidth = metrics.widthPixels

        var maxRes = 1280.0
        if (metrics.scaledDensity >= 3.0f) {
            maxRes = 1920.0
        }
        
        if (metrics.widthPixels > metrics.heightPixels) {
            var rate = metrics.widthPixels / maxRes
            if (rate > 1.5) rate = 1.5
            mDisplayWidth = maxRes.toInt()
            mDisplayHeight = (metrics.heightPixels / rate).toInt()
        } else {
            var rate = metrics.heightPixels / maxRes
            if (rate > 1.5) rate = 1.5
            mDisplayHeight = maxRes.toInt()
            mDisplayWidth = (metrics.widthPixels / rate).toInt()
        }
        
        // Ensure dimensions are even (required for video encoding)
        mDisplayWidth = mDisplayWidth and 0xFFFFFFFE.toInt()
        mDisplayHeight = mDisplayHeight and 0xFFFFFFFE.toInt()
        
        Log.d(TAG, "Resolution: ${mDisplayWidth}x${mDisplayHeight}")
    }

    private fun getOutputFile(): String {
        // Save to public Movies/Viz directory
        val moviesDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            "Viz"
        )
        if (!moviesDir.exists()) {
            val created = moviesDir.mkdirs()
            Log.d(TAG, "Created directory: ${moviesDir.absolutePath}, success: $created")
        }
        val outputFile = File(moviesDir, "$videoName.mp4")
        Log.d(TAG, "Output file: ${outputFile.absolutePath}")
        return outputFile.absolutePath
    }

    // ==================== Simple MediaRecorder (for MIC audio) ====================
    
    private fun startRecordingWithMediaRecorder() {
        mFileName = getOutputFile()
        Log.d(TAG, "Recording to: $mFileName")
        
        mMediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(pluginBinding!!.applicationContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        
        mMediaRecorder?.apply {
            if (recordAudio) {
                setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            
            if (recordAudio) {
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(AUDIO_BIT_RATE)
                setAudioSamplingRate(AUDIO_SAMPLE_RATE)
            }
            
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setOutputFile(mFileName)
            setVideoSize(mDisplayWidth, mDisplayHeight)
            setVideoEncodingBitRate(5 * mDisplayWidth * mDisplayHeight)
            setVideoFrameRate(VIDEO_FRAME_RATE)
            
            prepare()
        }
        
        mVirtualDisplay = mMediaProjection?.createVirtualDisplay(
            "ScreenRecording",
            mDisplayWidth, mDisplayHeight, mScreenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            mMediaRecorder?.surface, null, null
        )
        
        mMediaRecorder?.start()
        Log.d(TAG, "✅ Recording started with MediaRecorder")
    }
    
    private fun stopRecordingWithMediaRecorder() {
        try {
            mMediaRecorder?.apply {
                stop()
                reset()
                release()
            }
            mMediaRecorder = null
            
            mVirtualDisplay?.release()
            mVirtualDisplay = null
            
            mMediaProjection?.stop()
            mMediaProjection = null
            
            // Scan file to make it visible to other apps
            scanMediaFile(mFileName!!)
            
            Log.d(TAG, "✅ Recording stopped: $mFileName")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping MediaRecorder: ${e.message}", e)
        }
    }

    // ==================== Internal Audio Capture (Android 10+) ====================
    
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun startRecordingWithInternalAudio() {
        mFileName = getOutputFile()
        Log.d(TAG, "Recording with internal audio to: $mFileName")
        
        isRecording.set(true)
        muxerStarted.set(false)
        videoTrackIndex = -1
        audioTrackIndex = -1
        
        // Setup MediaMuxer
        mediaMuxer = MediaMuxer(mFileName!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        
        // Setup threads
        videoEncoderThread = HandlerThread("VideoEncoder").apply { start() }
        audioEncoderThread = HandlerThread("AudioEncoder").apply { start() }
        videoHandler = Handler(videoEncoderThread!!.looper)
        audioHandler = Handler(audioEncoderThread!!.looper)
        
        // Setup video encoder
        setupVideoEncoder()
        
        // Setup audio capture with AudioPlaybackCapture
        setupAudioCapture()
        
        // Create VirtualDisplay
        mVirtualDisplay = mMediaProjection?.createVirtualDisplay(
            "ScreenRecording",
            mDisplayWidth, mDisplayHeight, mScreenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            inputSurface, null, null
        )
        
        Log.d(TAG, "✅ Recording started with internal audio capture")
    }
    
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun setupVideoEncoder() {
        val format = MediaFormat.createVideoFormat(VIDEO_MIME_TYPE, mDisplayWidth, mDisplayHeight).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 5 * mDisplayWidth * mDisplayHeight)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VIDEO_I_FRAME_INTERVAL)
        }
        
        videoEncoder = MediaCodec.createEncoderByType(VIDEO_MIME_TYPE).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = createInputSurface()
            start()
        }
        
        // Start draining video encoder
        videoHandler?.post { drainVideoEncoder() }
        
        Log.d(TAG, "Video encoder setup complete")
    }
    
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun setupAudioCapture() {
        try {
            // Create AudioPlaybackCaptureConfiguration
            val config = AudioPlaybackCaptureConfiguration.Builder(mMediaProjection!!)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            
            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(AUDIO_SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            
            val bufferSize = AudioRecord.getMinBufferSize(
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ) * 2
            
            audioRecord = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(bufferSize)
                .setAudioPlaybackCaptureConfig(config)
                .build()
            
            // Setup audio encoder
            val audioEncoderFormat = MediaFormat.createAudioFormat(AUDIO_MIME_TYPE, AUDIO_SAMPLE_RATE, AUDIO_CHANNEL_COUNT).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BIT_RATE)
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }
            
            audioEncoder = MediaCodec.createEncoderByType(AUDIO_MIME_TYPE).apply {
                configure(audioEncoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            
            // Start audio recording thread
            audioRecord?.startRecording()
            audioRecordThread = Thread { recordAudio() }.apply { start() }
            
            // Start draining audio encoder
            audioHandler?.post { drainAudioEncoder() }
            
            Log.d(TAG, "Audio capture setup complete")
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to setup audio capture: ${e.message}", e)
            // Continue without audio if setup fails
        }
    }
    
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun recordAudio() {
        val bufferSize = 4096
        val buffer = ByteArray(bufferSize)
        
        while (isRecording.get() && audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            val bytesRead = audioRecord?.read(buffer, 0, bufferSize) ?: -1
            
            if (bytesRead > 0) {
                // Feed data to audio encoder
                val inputBufferIndex = audioEncoder?.dequeueInputBuffer(10000) ?: -1
                if (inputBufferIndex >= 0) {
                    val inputBuffer = audioEncoder?.getInputBuffer(inputBufferIndex)
                    inputBuffer?.clear()
                    inputBuffer?.put(buffer, 0, bytesRead)
                    audioEncoder?.queueInputBuffer(
                        inputBufferIndex, 0, bytesRead,
                        System.nanoTime() / 1000, 0
                    )
                }
            }
        }
        
        // Signal end of stream
        val inputBufferIndex = audioEncoder?.dequeueInputBuffer(10000) ?: -1
        if (inputBufferIndex >= 0) {
            audioEncoder?.queueInputBuffer(
                inputBufferIndex, 0, 0,
                System.nanoTime() / 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM
            )
        }
    }
    
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun drainVideoEncoder() {
        val bufferInfo = MediaCodec.BufferInfo()
        
        while (isRecording.get()) {
            val outputBufferIndex = videoEncoder?.dequeueOutputBuffer(bufferInfo, 10000) ?: -1
            
            when {
                outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(this) {
                        if (!muxerStarted.get()) {
                            val format = videoEncoder?.outputFormat
                            videoTrackIndex = mediaMuxer?.addTrack(format!!) ?: -1
                            Log.d(TAG, "Video track added: $videoTrackIndex")
                            tryStartMuxer()
                        }
                    }
                }
                outputBufferIndex >= 0 -> {
                    val outputBuffer = videoEncoder?.getOutputBuffer(outputBufferIndex)
                    
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        bufferInfo.size = 0
                    }
                    
                    if (bufferInfo.size > 0 && muxerStarted.get()) {
                        outputBuffer?.position(bufferInfo.offset)
                        outputBuffer?.limit(bufferInfo.offset + bufferInfo.size)
                        synchronized(this) {
                            mediaMuxer?.writeSampleData(videoTrackIndex, outputBuffer!!, bufferInfo)
                        }
                    }
                    
                    videoEncoder?.releaseOutputBuffer(outputBufferIndex, false)
                    
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        break
                    }
                }
            }
        }
    }
    
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun drainAudioEncoder() {
        val bufferInfo = MediaCodec.BufferInfo()
        
        while (isRecording.get() || audioRecordThread?.isAlive == true) {
            val outputBufferIndex = audioEncoder?.dequeueOutputBuffer(bufferInfo, 10000) ?: -1
            
            when {
                outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(this) {
                        if (!muxerStarted.get()) {
                            val format = audioEncoder?.outputFormat
                            audioTrackIndex = mediaMuxer?.addTrack(format!!) ?: -1
                            Log.d(TAG, "Audio track added: $audioTrackIndex")
                            tryStartMuxer()
                        }
                    }
                }
                outputBufferIndex >= 0 -> {
                    val outputBuffer = audioEncoder?.getOutputBuffer(outputBufferIndex)
                    
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        bufferInfo.size = 0
                    }
                    
                    if (bufferInfo.size > 0 && muxerStarted.get()) {
                        outputBuffer?.position(bufferInfo.offset)
                        outputBuffer?.limit(bufferInfo.offset + bufferInfo.size)
                        synchronized(this) {
                            mediaMuxer?.writeSampleData(audioTrackIndex, outputBuffer!!, bufferInfo)
                        }
                    }
                    
                    audioEncoder?.releaseOutputBuffer(outputBufferIndex, false)
                    
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        break
                    }
                }
            }
        }
    }
    
    private fun tryStartMuxer() {
        if (videoTrackIndex >= 0 && audioTrackIndex >= 0 && !muxerStarted.get()) {
            mediaMuxer?.start()
            muxerStarted.set(true)
            Log.d(TAG, "MediaMuxer started")
        }
    }
    
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun stopRecordingWithInternalAudio() {
        Log.d(TAG, "Stopping recording with internal audio...")
        
        isRecording.set(false)
        
        try {
            // Stop audio recording
            audioRecord?.stop()
            audioRecordThread?.join(2000)
            
            // Signal video encoder to stop
            videoEncoder?.signalEndOfInputStream()
            
            // Wait for encoders to finish
            Thread.sleep(500)
            
            // Release resources
            audioRecord?.release()
            audioRecord = null
            
            videoEncoder?.stop()
            videoEncoder?.release()
            videoEncoder = null
            
            audioEncoder?.stop()
            audioEncoder?.release()
            audioEncoder = null
            
            inputSurface?.release()
            inputSurface = null
            
            mVirtualDisplay?.release()
            mVirtualDisplay = null
            
            mediaMuxer?.stop()
            mediaMuxer?.release()
            mediaMuxer = null
            
            mMediaProjection?.stop()
            mMediaProjection = null
            
            videoEncoderThread?.quitSafely()
            audioEncoderThread?.quitSafely()
            
            // Scan file to make it visible to other apps
            scanMediaFile(mFileName!!)
            
            Log.d(TAG, "✅ Recording stopped with internal audio: $mFileName")
            
            // Verify file
            val file = File(mFileName!!)
            if (file.exists()) {
                Log.d(TAG, "   File size: ${file.length() / 1024} KB")
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping recording: ${e.message}", e)
        }
    }

    private fun scanMediaFile(filePath: String) {
        try {
            val file = File(filePath)
            if (!file.exists()) {
                Log.e(TAG, "File does not exist, cannot scan: $filePath")
                return
            }
            
            val context = pluginBinding!!.applicationContext
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // For Android 10+, use MediaStore API
                val contentValues = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Viz")
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                    put(MediaStore.Video.Media.DATE_ADDED, System.currentTimeMillis() / 1000)
                    put(MediaStore.Video.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000)
                }
                
                val uri = context.contentResolver.insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                )
                
                if (uri != null) {
                    // Copy file content to MediaStore
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        file.inputStream().use { input ->
                            input.copyTo(output)
                        }
                    }
                    // Delete original file since it's now in MediaStore
                    file.delete()
                    Log.d(TAG, "✅ File added to MediaStore: $uri")
                } else {
                    Log.e(TAG, "Failed to insert into MediaStore")
                }
            } else {
                // For Android 9 and below, use MediaScannerConnection
                @Suppress("DEPRECATION")
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(filePath),
                    arrayOf("video/mp4")
                ) { path, uri ->
                    Log.d(TAG, "✅ File scanned: $path -> $uri")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning media file: ${e.message}", e)
        }
    }

    private fun cleanup() {
        mMediaRecorder?.reset()
        mMediaRecorder?.release()
        mMediaRecorder = null
        mVirtualDisplay?.release()
        mVirtualDisplay = null
        mMediaProjection?.stop()
        mMediaProjection = null
    }

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        pluginBinding = binding
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {}

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        activityBinding = binding
        val channel = MethodChannel(pluginBinding!!.binaryMessenger, "flutter_screen_recording")
        channel.setMethodCallHandler(this)
        activityBinding!!.addActivityResultListener(this)
    }

    override fun onDetachedFromActivityForConfigChanges() {}

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
        activityBinding = binding
    }

    override fun onDetachedFromActivity() {}

    inner class MediaProjectionCallback : MediaProjection.Callback() {
        override fun onStop() {
            cleanup()
        }
    }
}
