# Sửa lỗi chia sẻ file video

## Vấn đề
Khi ghi video xong và cố gắng share, gặp lỗi:
```
PlatformException(Share failed, /storage/emulated/0/Android/data/com.kapipi.vindio.dev/cache/recording_1769347377072.mp4: The source file doesn't exist
```

## Nguyên nhân
1. **File được lưu trong cache directory** - Đây là thư mục private của app, khó access từ bên ngoài
2. **MediaRecorder chưa được release đúng cách** - File có thể chưa được flush hoàn toàn
3. **Quyền truy cập file** - Cache directory có thể không share được trực tiếp

## Giải pháp đã áp dụng

### 1. Đổi vị trí lưu file
Thay vì lưu vào cache directory:
```kotlin
// CŨ (có vấn đề)
mFileName = pluginBinding!!.applicationContext.externalCacheDir?.absolutePath
mFileName += "/$videoName.mp4"
```

Giờ lưu vào thư mục Movies public:
```kotlin
// MỚI (đã sửa)
val moviesDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    // Android 10+ use app-specific external files directory
    File(pluginBinding!!.applicationContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "")
} else {
    // Before Android 10, use public Movies directory
    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Vindio")
}

if (!moviesDir.exists()) {
    moviesDir.mkdirs()
}

mFileName = File(moviesDir, "$videoName.mp4").absolutePath
```

### 2. Cải thiện việc release MediaRecorder
```kotlin
// Properly release MediaRecorder
mMediaRecorder?.apply {
    try {
        stop()
    } catch (e: Exception) {
        Log.e("ScreenRecorder", "Error stopping recorder: ${e.message}")
    }
    reset()
    release()  // ← Thêm release() để giải phóng tài nguyên
}
mMediaRecorder = null
```

### 3. Verify file tồn tại trước khi trả về
```kotlin
// Verify file exists
mFileName?.let { path ->
    val file = File(path)
    if (file.exists()) {
        Log.d("ScreenRecorder", "Video saved successfully: $path (${file.length()} bytes)")
    } else {
        Log.e("ScreenRecorder", "Video file does not exist: $path")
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
