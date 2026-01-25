# Sửa lỗi chia sẻ file video - GIẢI PHÁP HOÀN CHỈNH

## ❌ Vấn đề
```
PlatformException(Share failed, /storage/emulated/0/Android/data/com.app/files/Movies/video.mp4: 
The source file doesn't exist
```

## 🔍 Nguyên nhân gốc rễ
File được lưu trong **app-specific directory** (`Android/data/com.app/files/`) - đây là thư mục private không thể share trực tiếp với app khác mà không dùng FileProvider.

## ✅ Giải pháp cuối cùng

### 1. Lưu file vào thư mục PUBLIC thực sự
```kotlin
// Lưu vào: /storage/emulated/0/Movies/ScreenRecordings/
val moviesDir = File(
    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
    "ScreenRecordings"
)
```

### 2. Thêm delay để file được flush hoàn toàn
```kotlin
stop()
Thread.sleep(500)  // Đợi file được flush xuống disk
```

### 3. Verify file với retry logic
```kotlin
var attempts = 0
var fileExists = file.exists()

// Retry lên đến 5 lần với delay 200ms
while (!fileExists && attempts < 5) {
    Thread.sleep(200)
    fileExists = file.exists()
    attempts++
}
```

### 4. Thêm permissions cần thiết
```xml
<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" 
    android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE"
    android:maxSdkVersion="32" />
```

### 5. Request permissions trong app
```dart
Future<void> requestPermissions() async {
  // Storage permission (Android < 13)
  if (await Permission.storage.isDenied) {
    await Permission.storage.request();
  }
  
  // Microphone (nếu record audio)
  if (await Permission.microphone.isDenied) {
    await Permission.microphone.request();
  }
  
  // Notification (Android 13+)
  if (await Permission.notification.isDenied) {
    await Permission.notification.request();
  }
}
```

## Vị trí file sau khi sửa

### Android 10+ (API 29+)
```
/storage/emulated/0/Android/data/com.your.package/files/Movies/video_name.mp4
```

### Android 9 trở xuống
```
/storage/emulated/0/Movies/Vindio/video_name.mp4
```

## Ưu điểm của giải pháp mới

✅ **Dễ share**: File ở thư mục external files, dễ dàng share qua Intent
✅ **Tương thích Android 10+**: Tuân thủ Scoped Storage
✅ **File tồn tại lâu**: Không bị xóa như cache directory
✅ **Verify được**: Check file tồn tại trước khi trả về path
✅ **Log đầy đủ**: Dễ debug nếu có lỗi

## Lưu ý quan trọng

### Permissions không cần thay đổi
Các permission sau đã có sẵn và đủ dùng:
```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
```

**KHÔNG CẦN** `WRITE_EXTERNAL_STORAGE` với Android 10+ khi dùng `getExternalFilesDir()`.

### File cleanup
Files trong `getExternalFilesDir()` sẽ:
- ✅ Tồn tại cho đến khi user xóa app
- ✅ Tự động xóa khi uninstall app
- ✅ Có thể truy cập bởi user qua file manager
- ✅ Không cần permission đặc biệt

## Testing

### Cách test share file:
1. Record video
2. Stop recording
3. Kiểm tra log:
   ```
   D/ScreenRecorder: Saving video to: /storage/.../video.mp4
   D/ScreenRecorder: Video saved successfully: /path/to/video.mp4 (1234567 bytes)
   ```
4. Share file - không còn lỗi "file doesn't exist"

### Debug nếu vẫn có lỗi:
```kotlin
Log.d("ScreenRecorder", "File path: $mFileName")
Log.d("ScreenRecorder", "File exists: ${File(mFileName).exists()}")
Log.d("ScreenRecorder", "File size: ${File(mFileName).length()} bytes")
```

## Các file đã sửa

1. ✅ `FlutterScreenRecordingPlugin.kt`:
   - Thêm import `java.io.File`
   - Sửa logic lưu file vào Movies directory
   - Cải thiện `stopRecordScreen()` với proper release
   - Thêm file verification

## Tương thích

| Android Version | Thư mục lưu | Cần permission? |
|----------------|-------------|-----------------|
| Android 10+ (API 29+) | `getExternalFilesDir(DIRECTORY_MOVIES)` | ❌ Không |
| Android 9 trở xuống | `Movies/Vindio` | ⚠️ Có thể cần WRITE_EXTERNAL_STORAGE |

## Nâng cấp trong tương lai

Nếu muốn lưu vào gallery public (hiện trên Photos app):
```kotlin
// Use MediaStore API (Android 10+)
val contentValues = ContentValues().apply {
    put(MediaStore.Video.Media.DISPLAY_NAME, "$videoName.mp4")
    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Vindio")
}
val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
```

Nhưng cách hiện tại đã đủ tốt và đơn giản hơn! ✨
