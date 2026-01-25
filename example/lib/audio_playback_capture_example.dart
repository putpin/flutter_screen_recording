import 'package:flutter/material.dart';
import 'package:flutter_screen_recording/flutter_screen_recording.dart';

/// Example showing how to use Audio Playback Capture
/// to record screen with internal audio from apps/games
class AudioPlaybackCaptureExample extends StatefulWidget {
  @override
  _AudioPlaybackCaptureExampleState createState() =>
      _AudioPlaybackCaptureExampleState();
}

class _AudioPlaybackCaptureExampleState
    extends State<AudioPlaybackCaptureExample> {
  bool _isRecording = false;
  String _videoPath = '';

  // Record screen with internal audio (Android 10+)
  // This captures audio from apps like YouTube, Spotify, games, etc.
  Future<void> _startRecordingWithInternalAudio() async {
    try {
      bool started =
          await FlutterScreenRecording.startRecordScreenWithInternalAudio(
        'my_recording_${DateTime.now().millisecondsSinceEpoch}',
        titleNotification: 'Screen Recording',
        messageNotification: 'Recording screen with internal audio',
      );

      if (started) {
        setState(() {
          _isRecording = true;
        });
        print('Started recording with internal audio');
      } else {
        print('Failed to start recording');
      }
    } catch (e) {
      print('Error starting recording: $e');
    }
  }

  // Record screen with microphone audio
  Future<void> _startRecordingWithMicrophone() async {
    try {
      bool started = await FlutterScreenRecording.startRecordScreenAndAudio(
        'my_recording_${DateTime.now().millisecondsSinceEpoch}',
        titleNotification: 'Screen Recording',
        messageNotification: 'Recording screen with microphone',
      );

      if (started) {
        setState(() {
          _isRecording = true;
        });
        print('Started recording with microphone');
      }
    } catch (e) {
      print('Error starting recording: $e');
    }
  }

  // Record screen without audio
  Future<void> _startRecordingWithoutAudio() async {
    try {
      bool started = await FlutterScreenRecording.startRecordScreen(
        'my_recording_${DateTime.now().millisecondsSinceEpoch}',
        titleNotification: 'Screen Recording',
        messageNotification: 'Recording screen',
      );

      if (started) {
        setState(() {
          _isRecording = true;
        });
        print('Started recording without audio');
      }
    } catch (e) {
      print('Error starting recording: $e');
    }
  }

  // Stop recording
  Future<void> _stopRecording() async {
    try {
      String path = await FlutterScreenRecording.stopRecordScreen;
      setState(() {
        _isRecording = false;
        _videoPath = path;
      });
      print('Recording stopped. Video saved at: $path');
    } catch (e) {
      print('Error stopping recording: $e');
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('Audio Playback Capture Demo'),
      ),
      body: Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Text(
              _isRecording ? 'Recording...' : 'Not Recording',
              style: TextStyle(fontSize: 24, fontWeight: FontWeight.bold),
            ),
            SizedBox(height: 20),
            if (_videoPath.isNotEmpty)
              Text(
                'Last video: $_videoPath',
                textAlign: TextAlign.center,
              ),
            SizedBox(height: 40),
            if (!_isRecording) ...[
              ElevatedButton.icon(
                icon: Icon(Icons.music_note),
                label: Text('Record with Internal Audio (Android 10+)'),
                onPressed: _startRecordingWithInternalAudio,
                style: ElevatedButton.styleFrom(
                  padding: EdgeInsets.symmetric(horizontal: 20, vertical: 15),
                ),
              ),
              SizedBox(height: 10),
              ElevatedButton.icon(
                icon: Icon(Icons.mic),
                label: Text('Record with Microphone'),
                onPressed: _startRecordingWithMicrophone,
                style: ElevatedButton.styleFrom(
                  padding: EdgeInsets.symmetric(horizontal: 20, vertical: 15),
                ),
              ),
              SizedBox(height: 10),
              ElevatedButton.icon(
                icon: Icon(Icons.videocam),
                label: Text('Record without Audio'),
                onPressed: _startRecordingWithoutAudio,
                style: ElevatedButton.styleFrom(
                  padding: EdgeInsets.symmetric(horizontal: 20, vertical: 15),
                ),
              ),
            ] else
              ElevatedButton.icon(
                icon: Icon(Icons.stop),
                label: Text('Stop Recording'),
                onPressed: _stopRecording,
                style: ElevatedButton.styleFrom(
                  backgroundColor: Colors.red,
                  padding: EdgeInsets.symmetric(horizontal: 20, vertical: 15),
                ),
              ),
            SizedBox(height: 40),
            Card(
              margin: EdgeInsets.all(20),
              child: Padding(
                padding: EdgeInsets.all(15),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      'How to test Internal Audio Capture:',
                      style: TextStyle(
                        fontWeight: FontWeight.bold,
                        fontSize: 16,
                      ),
                    ),
                    SizedBox(height: 10),
                    Text('1. Open YouTube, Spotify, or any music app'),
                    Text('2. Start recording with internal audio'),
                    Text('3. Play some music or video'),
                    Text('4. Stop recording'),
                    Text('5. Check the recorded video - it should have audio!'),
                    SizedBox(height: 10),
                    Text(
                      '⚠️ Requires Android 10+ for internal audio capture',
                      style: TextStyle(
                        color: Colors.orange,
                        fontStyle: FontStyle.italic,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
