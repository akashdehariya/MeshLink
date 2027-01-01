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
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure Android Camera2 offline video call engine.
 * Captures front/back frames, rotates & compresses to JPEG, and emits frames over the mesh transport.
 * Zero native WebRTC binary bloat — tiny APK, works over both WiFi Hotspot and Nearby Connections!
 */
class VideoCallEngine(
    private val context: Context,
    private val onLocalFrame: (Bitmap) -> Unit,
    private val onEncodedFrame: (ByteArray) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val active = AtomicBoolean(false)
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var useFront = true
    private var lowBitrate = false
    private var lastFrameMs = 0L

    fun setLowBitrate(value: Boolean) {
        lowBitrate = value
    }

    @SuppressLint("MissingPermission")
    fun start(front: Boolean = true, lowBitrateMode: Boolean = false) {
        stop()
        useFront = front
        lowBitrate = lowBitrateMode
        active.set(true)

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

            val width = 320
            val height = 240
            val reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ ir ->
                val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val now = System.currentTimeMillis()
                    val minInterval = if (lowBitrate) 220L else 110L // ~4.5fps / ~9fps
                    if (active.get() && now - lastFrameMs >= minInterval) {
                        lastFrameMs = now
                        processImage(img, front)
                    }
                } catch (_: Exception) {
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

    private fun processImage(image: Image, isFront: Boolean) {
        val nv21 = yuv420ToNv21(image)
        val yuv = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
        val rawOut = ByteArrayOutputStream()
        yuv.compressToJpeg(Rect(0, 0, image.width, image.height), 55, rawOut)
        val rawBytes = rawOut.toByteArray()
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return

        val matrix = Matrix().apply {
            postRotate(if (isFront) 270f else 90f)
            if (isFront) postScale(-1f, 1f)
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()

        val jpegOut = ByteArrayOutputStream()
        rotated.compress(Bitmap.CompressFormat.JPEG, if (lowBitrate) 38 else 52, jpegOut)
        onLocalFrame(rotated)
        onEncodedFrame(jpegOut.toByteArray())
    }

    private fun yuv420ToNv21(image: Image): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val uvSize = width * height / 4
        val nv21 = ByteArray(ySize + uvSize * 2)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        var pos = 0
        for (row in 0 until height) {
            yBuf.position(row * yPlane.rowStride)
            yBuf.get(nv21, pos, width)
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
                nv21[pos++] = vBuf.get(row * vRowStride + col * vPixelStride)
                nv21[pos++] = uBuf.get(row * uRowStride + col * uPixelStride)
            }
        }
        return nv21
    }

    fun switchCamera() {
        start(front = !useFront, lowBitrateMode = lowBitrate)
    }

    fun stop() {
        active.set(false)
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
}
