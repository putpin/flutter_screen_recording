# Audio Playback Capture Implementation

## Overview
This plugin now supports **Audio Playback Capture** for Android 10+ (API level 29 and above), allowing you to record internal audio from apps and games during screen recording.

## What is Audio Playback Capture?
Audio Playback Capture is an Android feature that allows apps to capture audio that other apps are playing. This is perfect for:
- Recording gameplay with game audio
- Recording app tutorials with app sound effects
- Capturing music or video playback from other apps
- Recording system sounds

## Key Features
- ✅ Captures internal audio from apps and games (Android 10+)
- ✅ Works without requiring microphone permission for internal audio
- ✅ Supports three recording modes:
  - Screen only (no audio)
  - Screen + Microphone audio
  - Screen + Internal audio (Android 10+)
- ✅ Automatic fallback to microphone if playback capture fails
- ✅ Compatible with older Android versions (gracefully degrades)

## How to Use

### 1. Record Screen with Internal Audio (Android 10+)
```dart
bool started = await FlutterScreenRecording.startRecordScreenWithInternalAudio(
  "video_name",
  titleNotification: "Recording Screen",
  messageNotification: "Your screen is being recorded",
);
```

### 2. Record Screen with Microphone Audio
```dart
bool started = await FlutterScreenRecording.startRecordScreenAndAudio(
  "video_name",
  titleNotification: "Recording Screen",
  messageNotification: "Your screen is being recorded",
);
```

### 3. Record Screen Only (No Audio)
```dart
bool started = await FlutterScreenRecording.startRecordScreen(
  "video_name",
  titleNotification: "Recording Screen",
  messageNotification: "Your screen is being recorded",
);
```

### 4. Stop Recording
```dart
String path = await FlutterScreenRecording.stopRecordScreen;
print("Video saved at: $path");
```

## Technical Implementation

### Android Side (Kotlin)
The implementation uses:
- `AudioPlaybackCaptureConfiguration` - Configures which audio to capture
- `AudioRecord.Builder` - Creates the audio recorder with playback capture config
- `MediaProjection` - Required for both screen and audio capture
- Audio matching for: USAGE_MEDIA, USAGE_GAME, USAGE_UNKNOWN

### Configuration Details
```kotlin
val config = AudioPlaybackCaptureConfiguration.Builder(mMediaProjection)
    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)     // Media players
    .addMatchingUsage(AudioAttributes.USAGE_GAME)      // Games
    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)   // Other audio
    .build()

val audioFormat = AudioFormat.Builder()
    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
    .setSampleRate(44100)
    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
    .build()
```

## Permissions Required

### For Internal Audio Capture (Android 10+):
```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
```

### For Microphone Audio:
```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
```

**Note:** Internal audio capture does NOT require RECORD_AUDIO permission since it's capturing system audio playback, not microphone input.

## Compatibility

| Feature | Android Version | Notes |
|---------|----------------|-------|
| Screen Recording | Android 5.0+ (API 21+) | ✅ Fully supported |
| Microphone Audio | Android 5.0+ (API 21+) | ✅ Fully supported |
| Internal Audio Capture | Android 10+ (API 29+) | ✅ Audio Playback Capture |
| Internal Audio Capture | Below Android 10 | ⚠️ Falls back to microphone |

## Limitations

1. **Android 10+ Required**: Audio Playback Capture only works on Android 10 (API 29) and above
2. **App Audio Only**: Can only capture audio from apps that allow their audio to be captured (most apps do)
3. **No System Sounds**: Some system sounds may not be captured depending on device manufacturer
4. **MediaProjection Required**: Screen recording permission is required for audio playback capture

## Apps That May Block Audio Capture
Some apps may opt-out of audio playback capture for security reasons:
- Banking apps
- Payment apps
- Apps with DRM-protected content (Netflix, Disney+, etc.)

## Testing

To test the internal audio capture:
1. Start a music/video player app
2. Begin screen recording with internal audio
3. Play media in the background
4. Stop recording
5. Check if the recorded video has the audio from the media player

## Troubleshooting

### No Audio in Recording
- Verify device is running Android 10+
- Check that the app playing audio allows audio capture
- Ensure MediaProjection permission was granted
- Try playing audio from a different app (YouTube, Spotify, etc.)

### Falls Back to Microphone
- Check Android version (must be 10+)
- Look at logs for "Audio Playback Capture configured successfully"
- Verify MediaProjection is initialized before audio setup

### Audio Quality Issues
- Audio is recorded at 44.1kHz stereo by default
- Encoding bitrate is 128kbps AAC
- These can be adjusted in the Kotlin code if needed

## Code References

### Modified Files:
1. `FlutterScreenRecordingPlugin.kt` - Main implementation
2. `flutter_screen_recording.dart` - Flutter API
3. `method_channel_flutter_screen_recording.dart` - Method channel
4. `flutter_screen_recording_platform_interface.dart` - Platform interface

### Key Methods:
- `setupAudioPlaybackCapture()` - Configures audio playback capture
- `startRecordScreenWithInternalAudio()` - Dart API for internal audio
- Audio cleanup in `stopRecordScreen()`

## Future Improvements
- [ ] Mix internal audio with microphone audio
- [ ] Allow custom audio usage types selection
- [ ] Support audio-only recording
- [ ] Real-time audio level monitoring
- [ ] Custom audio encoding settings from Flutter side
