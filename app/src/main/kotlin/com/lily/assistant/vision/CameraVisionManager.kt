package com.lily.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ক্যামেরা দিয়ে একটা ছবি তুলে দেখা/প্রশ্নের উত্তর।
 * দরকার: CAMERA পারমিশন (রানটাইমে)। owner = Activity বা LifecycleService।
 * ব্যবহার: CameraVisionManager.look(this, this, "সামনে কী আছে?")
 */
object CameraVisionManager {

    suspend fun capture(context: Context, owner: LifecycleOwner, front: Boolean = false): Bitmap? =
        withContext(Dispatchers.Main) {
            val provider = try { awaitProvider(context) } catch (e: Exception) { return@withContext null }
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            val selector =
                if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                provider.bindToLifecycle(owner, selector, capture)
                delay(600) // এক্সপোজার ঠিক হওয়ার সময়
                suspendCancellableCoroutine<Bitmap?> { cont ->
                    capture.takePicture(
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val bmp = try {
                                    val b = image.toBitmap()
                                    val m = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                                    Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
                                } catch (e: Exception) {
                                    null
                                } finally {
                                    image.close()
                                }
                                if (cont.isActive) cont.resume(bmp)
                            }

                            override fun onError(exception: ImageCaptureException) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    )
                }
            } catch (e: Exception) {
                null
            } finally {
                provider.unbindAll()
            }
        }

    suspend fun look(
        context: Context,
        owner: LifecycleOwner,
        question: String = "What is in front of the camera?",
        front: Boolean = false
    ): String {
        val bmp = capture(context, owner, front) ?: return "ক্যামেরা থেকে ছবি পাইনি।"
        return VisualQuestionAnswerManager.ask(bmp, question)
    }

    private suspend fun awaitProvider(context: Context): ProcessCameraProvider =
        suspendCancellableCoroutine { cont ->
            val f = ProcessCameraProvider.getInstance(context)
            f.addListener({
                try { cont.resume(f.get()) } catch (e: Exception) { cont.resumeWithException(e) }
            }, ContextCompat.getMainExecutor(context))
        }
}
