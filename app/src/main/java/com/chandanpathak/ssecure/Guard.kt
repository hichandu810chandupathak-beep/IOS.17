package com.chandanpathak.ssecure

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** A 15 second alarm. A clean sine sweep below full scale, so the speaker is not overdriven. */
object Siren {
    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var audio: AudioManager? = null
    private var oldVolume = 0

    fun start(context: Context) {
        if (track != null) return
        val manager = context.applicationContext.getSystemService(AudioManager::class.java)
        val rate = 44100
        var phase = 0.0
        val samples = ShortArray(rate) { i ->
            val position = i.toDouble() / rate
            val sweep = if (position < 0.5) position * 2 else (1 - position) * 2
            phase += 2 * PI * (900 + 1600 * sweep) / rate
            (sin(phase) * Short.MAX_VALUE * 0.7).toInt().toShort()
        }
        val player = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        player.write(samples, 0, samples.size)
        player.setLoopPoints(0, samples.size, -1)
        oldVolume = manager.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching {
            manager.setStreamVolume(AudioManager.STREAM_ALARM, manager.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        player.play()
        track = player
        audio = manager
        handler.postDelayed(::stop, 15_000)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        val player = track ?: return
        track = null
        player.stop()
        player.release()
        runCatching { audio?.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0) }
    }
}

/** Records 8 seconds from the front camera while the lock is on screen. Stays on the phone. */
object Intruder {
    private val handler = Handler(Looper.getMainLooper())
    private var camera: CameraDevice? = null
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var busy = false
    private var recording = false

    fun folder(context: Context) = File(context.filesDir, "intruders").apply { mkdirs() }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun start(context: Context) {
        val app = context.applicationContext
        if (busy || !granted(app, Manifest.permission.CAMERA)) return
        busy = true
        runCatching {
            val manager = app.getSystemService(CameraManager::class.java)
            val id = manager.cameraIdList.first {
                manager.getCameraCharacteristics(it)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            }
            val rotation = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
            val output = File(folder(app), "${System.currentTimeMillis()}.mp4")
            val sound = granted(app, Manifest.permission.RECORD_AUDIO)
            val media = MediaRecorder(app).apply {
                if (sound) setAudioSource(MediaRecorder.AudioSource.MIC)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                if (sound) setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setVideoSize(640, 480)
                setVideoFrameRate(24)
                setVideoEncodingBitRate(1_500_000)
                setOrientationHint(rotation)
                setOutputFile(output.absolutePath)
                prepare()
            }
            file = output
            recorder = media
            manager.openCamera(id, app.mainExecutor, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (recorder !== media) return device.close()
                    camera = device
                    record(app, device, media)
                }
                override fun onDisconnected(device: CameraDevice) = stop()
                override fun onError(device: CameraDevice, error: Int) = stop()
            })
        }.onFailure { stop() }
    }

    private fun record(context: Context, device: CameraDevice, media: MediaRecorder) {
        runCatching {
            val surface = media.surface
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(surface) }
            device.createCaptureSession(
                SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(surface)),
                    context.mainExecutor,
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            if (recorder !== media) return
                            runCatching {
                                session.setRepeatingRequest(request.build(), null, handler)
                                media.start()
                                recording = true
                                handler.postDelayed(::stop, 8_000)
                            }.onFailure { stop() }
                        }
                        override fun onConfigureFailed(session: CameraCaptureSession) = stop()
                    }
                )
            )
        }.onFailure { stop() }
    }

    fun stop() {
        if (!busy) return
        handler.removeCallbacksAndMessages(null)
        val saved = recording && runCatching { recorder?.stop() }.isSuccess
        recorder?.release()
        camera?.close()
        recorder = null
        camera = null
        recording = false
        busy = false
        val video = file ?: return
        file = null
        if (saved) savePhoto(video) else video.delete()
    }

    /** The selfie is a frame from the video. Only the newest 20 captures are kept. */
    private fun savePhoto(video: File) {
        runCatching {
            val reader = MediaMetadataRetriever()
            reader.setDataSource(video.absolutePath)
            val frame = reader.getFrameAtTime(1_500_000)
            reader.release()
            File(video.path.removeSuffix(".mp4") + ".jpg").outputStream().use {
                frame?.compress(Bitmap.CompressFormat.JPEG, 90, it)
            }
        }
        video.parentFile?.listFiles { f -> f.extension == "mp4" }
            ?.sortedByDescending { it.name }
            ?.drop(20)
            ?.forEach {
                File(it.path.removeSuffix(".mp4") + ".jpg").delete()
                it.delete()
            }
    }
}
