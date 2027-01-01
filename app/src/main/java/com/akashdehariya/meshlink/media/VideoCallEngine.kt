package com.akashdehariya.meshlink.media

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import com.akashdehariya.meshlink.model.VideoQualityPreset
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optimized pure-Android Camera2 offline video call engine:
 *  - Single-pass NV21 rotation + JPEG compression (eliminates double JPEG encode/decode!)
 *  - Pre-allocated NV21 & ByteArrayOutputStream buffers to minimize GC pauses
 *  - Reads real CameraCharacteristics.SENSOR_ORIENTATION instead of hardcoded angles
 *  - AtomicBoolean processing guard cleanly drops overlapping frames
 *  - Dynamic VideoQualityPreset switching (AUTO, LOW_LATENCY, BALANCED, HD)
 */
class VideoCallEngine(
    private val context: Context,
    private val onLocalFrame: (Bitmap) -> Unit,
    private val onEncodedFrame: (ByteArray) -> Unit,
    private val onFrameDropped: () -> Unit = {}
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val active = AtomicBoolean(false)
    private val encodingBusy = AtomicBoolean(false)

    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var useFront = true
    private var sensorOrientation = 270
    private var lastFrameMs = 0L

    @Volatile private var qualityPreset: VideoQualityPreset = VideoQualityPreset.BALANCED
    @Volatile private var lowBitrate = false

    // Reusable buffers to avoid per-frame GC stalls
    private var nv21Buf = ByteArray(0)
    private var rotatedNv21Buf = ByteArray(0)
    private val jpegStream = ByteArrayOutputStream(24 * 1024)

    fun setQualityPreset(preset: VideoQualityPreset) {
        qualityPreset = preset
        lowBitrate = preset == VideoQualityPreset.LOW_LATENCY
    }

    fun setLowBitrate(value: Boolean) {
        lowBitrate = value
        if (value) qualityPreset = VideoQualityPreset.LOW_LATENCY
    }

    fun getCurrentPreset(): VideoQualityPreset = qualityPreset

    @SuppressLint("MissingPermission")
    fun start(
        front: Boolean = true,
        lowBitrateMode: Boolean = false,
        preset: VideoQualityPreset = if (lowBitrateMode) VideoQualityPreset.LOW_LATENCY else VideoQualityPreset.BALANCED
    ) {
        stop()
        useFront = front
        qualityPreset = preset
        lowBitrate = lowBitrateMode || preset == VideoQualityPreset.LOW_LATENCY
        active.set(true)
        encodingBusy.set(false)

        val cm = cameraManager ?: return
        val thread = HandlerThread("MeshVideoCapture").apply { start() }
        bgThread = thread
        bgHandler = Handler(thread.looper)

        try {
            val camId = cm.cameraIdList.firstOrNull { id ->
                val facing = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
                if (front) facing == CameraCharacteristics.LENS_FACING_FRONT
                else facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull() ?: return

            sensorOrientation = cm.getCameraCharacteristics(camId)
                .get(CameraCharacteristics.SENSOR_ORIENTATION) ?: if (front) 270 else 90

            val width = 320
            val height = 240
            val reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ ir ->
                val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val now = System.currentTimeMillis()
                    val minInterval = if (lowBitrate || qualityPreset == VideoQualityPreset.LOW_LATENCY) 100L else 66L
                    if (!active.get() || now - lastFrameMs < minInterval) return@setOnImageAvailableListener
                    if (!encodingBusy.compareAndSet(false, true)) {
                        onFrameDropped()
                        return@setOnImageAvailableListener
                    }
                    lastFrameMs = now
                    try {
                        processImageSinglePass(img, front)
                    } finally {
                        encodingBusy.set(false)
                    }
                } catch (_: Exception) {
                    encodingBusy.set(false)
                } finally {
                    img.close()
                }
            }, bgHandler)

            cm.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (!active.get()) {
                        device.close()
                        return
                    }
                    cameraDevice = device
                    startSession(device, reader)
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                }
            }, bgHandler)
        } catch (_: Exception) {
            stop()
        }
    }

    private fun startSession(device: CameraDevice, reader: ImageReader) {
        try {
            val surface = reader.surface
            @Suppress("DEPRECATION")
            device.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (!active.get()) return
                        captureSession = session
                        try {
                            val req = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(surface)
                            }.build()
                            session.setRepeatingRequest(req, null, bgHandler)
                        } catch (_: Exception) {
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) = Unit
                },
                bgHandler
            )
        } catch (_: Exception) {
        }
    }

    /**
     * Rotates NV21 in-memory once and compresses to JPEG ONCE (no decode+re-encode loop!).
     * Front camera stream stays un-mirrored so text reads correctly for the remote viewer.
     */
    private fun processImageSinglePass(image: Image, isFront: Boolean) {
        val w = image.width
        val h = image.height
        val required = w * h * 3 / 2
        if (nv21Buf.size != required) nv21Buf = ByteArray(required)
        if (rotatedNv21Buf.size != required) rotatedNv21Buf = ByteArray(required)

        fillNv21(image, nv21Buf)

        val deg = ((sensorOrientation % 360) + 360) % 360
        val outW: Int
        val outH: Int
        val yuvBytes: ByteArray

        when (deg) {
            90 -> {
                rotateNv21Clockwise90(nv21Buf, rotatedNv21Buf, w, h)
                yuvBytes = rotatedNv21Buf
                outW = h
                outH = w
            }
            270 -> {
                rotateNv21Clockwise270(nv21Buf, rotatedNv21Buf, w, h)
                yuvBytes = rotatedNv21Buf
                outW = h
                outH = w
            }
            180 -> {
                rotateNv21180(nv21Buf, rotatedNv21Buf, w, h)
                yuvBytes = rotatedNv21Buf
                outW = w
                outH = h
            }
            else -> {
                yuvBytes = nv21Buf
                outW = w
                outH = h
            }
        }

        val jpegQuality = qualityPreset.jpegQuality.coerceIn(38, 62)
        jpegStream.reset()
        YuvImage(yuvBytes, ImageFormat.NV21, outW, outH, null)
            .compressToJpeg(Rect(0, 0, outW, outH), jpegQuality, jpegStream)
        val encoded = jpegStream.toByteArray()

        // Emit encoded frame immediately for minimal latency
        onEncodedFrame(encoded)

        // Decode local preview bitmap for crisp PiP (mirrored only visually if needed via caller)
        val preview = BitmapFactory.decodeByteArray(encoded, 0, encoded.size)
        if (preview != null) {
            val outBmp = if (isFront) {
                // Keep text readable in un-mirrored mode for diagnostics; send un-mirrored bytes
                preview
            } else preview
            onLocalFrame(outBmp)
        }
    }

    private fun fillNv21(image: Image, dst: ByteArray) {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        var pos = 0
        for (row in 0 until height) {
            yBuf.position(row * yPlane.rowStride)
            yBuf.get(dst, pos, width)
            pos += width
        }

        val vBuf = vPlane.buffer
        val uBuf = uPlane.buffer
        val vRowStride = vPlane.rowStride
        val uRowStride = uPlane.rowStride
        val vPixelStride = vPlane.pixelStride
        val uPixelStride = uPlane.pixelStride
        val halfW = width / 2
        val halfH = height / 2
        for (row in 0 until halfH) {
            for (col in 0 until halfW) {
                dst[pos++] = vBuf.get(row * vRowStride + col * vPixelStride)
                dst[pos++] = uBuf.get(row * uRowStride + col * uPixelStride)
            }
        }
    }

    private fun rotateNv21Clockwise90(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
        var i = 0
        for (x in 0 until w) {
            for (y in h - 1 downTo 0) {
                dst[i++] = src[y * w + x]
            }
        }
        val uvStart = w * h
        var uPos = uvStart
        for (x in 0 until w step 2) {
            for (y in h / 2 - 1 downTo 0) {
                val srcIdx = uvStart + y * w + x
                dst[uPos++] = src[srcIdx]
                dst[uPos++] = src[srcIdx + 1]
            }
        }
    }

    private fun rotateNv21Clockwise270(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
        var i = 0
        for (x in w - 1 downTo 0) {
            for (y in 0 until h) {
                dst[i++] = src[y * w + x]
            }
        }
        val uvStart = w * h
        var uPos = uvStart
        for (x in w - 2 downTo 0 step 2) {
            for (y in 0 until h / 2) {
                val srcIdx = uvStart + y * w + x
                dst[uPos++] = src[srcIdx]
                dst[uPos++] = src[srcIdx + 1]
            }
        }
    }

    private fun rotateNv21180(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
        val ySize = w * h
        var i = 0
        for (idx in ySize - 1 downTo 0) {
            dst[i++] = src[idx]
        }
        for (idx in src.size - 2 downTo ySize step 2) {
            dst[i++] = src[idx]
            dst[i++] = src[idx + 1]
        }
    }

    fun switchCamera() {
        start(front = !useFront, lowBitrateMode = lowBitrate, preset = qualityPreset)
    }

    fun stop() {
        active.set(false)
        encodingBusy.set(false)
        try { captureSession?.close() } catch (_: Exception) {}
        captureSession = null
        try { cameraDevice?.close() } catch (_: Exception) {}
        cameraDevice = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { bgThread?.quitSafely() } catch (_: Exception) {}
        bgThread = null
        bgHandler = null
    }

    companion object {
        fun flipHorizontal(src: Bitmap): Bitmap {
            val m = Matrix().apply { postScale(-1f, 1f, src.width / 2f, src.height / 2f) }
            return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        }
    }
}
