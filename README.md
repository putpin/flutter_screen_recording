# flutter_screen_recording

A new Flutter plugin for record the screen. This plug-in requires Android SDK 21+ and iOS 10+

## Getting Started

This plugin can be used for record the screen on Android and iOS devices.

1. For start the recording

```dart
bool started = FlutterScreenRecording.startRecordScreen(videoName);
```

Or with microphone audio:

```dart
bool started = FlutterScreenRecording.startRecordScreenAndAudio(videoName);
```

Or with internal audio playback capture (Android 10+ only - captures app/game audio):

```dart
bool started = FlutterScreenRecording.startRecordScreenWithInternalAudio(videoName);
```

2. For stop the recording

```dart
String path = FlutterScreenRecording.stopRecordScreen;
```

## Android

Flutter_Screen_Recorder does not automatically request permissions. You must request them in your app using [permission_handler](https://pub.dev/packages/permission_handler).

### Required Permissions

Add the following permissions in your `android/app/src/main/AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" 
    android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE"
    android:maxSdkVersion="32" />
```

### Request Permissions in Your App

```dart
import 'package:permission_handler/permission_handler.dart';

Future<void> requestPermissions() async {
  // Request storage permission (for Android < 13)
  if (await Permission.storage.isDenied) {
    await Permission.storage.request();
  }
  
  // Request microphone permission (if recording audio)
  if (await Permission.microphone.isDenied) {
    await Permission.microphone.request();
  }
  
  // Request notification permission (Android 13+)
  if (await Permission.notification.isDenied) {
    await Permission.notification.request();
  }
}
```

### Video Storage Location

Videos are saved to: `/storage/emulated/0/Movies/ScreenRecordings/`

This location is:
- ✅ Accessible by file managers
- ✅ Can be shared directly without FileProvider
- ✅ Persists after app uninstall (user must delete manually)
- ✅ Visible in gallery apps

**Note:** In the last Android versions, a foreground service is required for screen recording. This plugin uses [flutter_foreground_task](https://pub.dev/packages/flutter_foreground_task).

## iOS

You only need add the permission message on the Info.plist

    <key>NSPhotoLibraryUsageDescription</key>
    <string>Save video in gallery</string>
    <key>NSMicrophoneUsageDescription</key>
    <string>Save audio in video</string>

## WEB

Just use it
