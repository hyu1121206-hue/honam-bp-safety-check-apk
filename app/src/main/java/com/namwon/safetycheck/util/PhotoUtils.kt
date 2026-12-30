package com.namwon.safetycheck.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.namwon.safetycheck.data.MAX_PHOTO_BASE64_CHARS
import com.namwon.safetycheck.data.PHOTO_MAX_SIDE_PX
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 무료 Spark 플랜 유지용 현장 사진 처리.
 * - 카메라/갤러리에서 받은 사진을 긴 변 800px 이하로 줄이고 EXIF 회전을 보정한 뒤
 *   JPEG 압축(품질 72→60→48→36)하여 Base64 문자열로 만듭니다.
 * - 결과가 MAX_PHOTO_BASE64_CHARS(600,000자) 이하일 때만 반환 → Firestore 문서 1MB 한도 안전.
 * - Firebase Storage(유료 Blaze/사용량 과금 가능)는 쓰지 않습니다. 향후 Storage 로 옮길 때는
 *   동일한 압축본을 업로드하고 submission.photoBase64 대신 photoUrl 을 쓰면 됩니다.
 */
object PhotoUtils {

    fun loadAndCompress(context: Context, uri: Uri, maxSide: Int = PHOTO_MAX_SIDE_PX): String? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sample = 1
            while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return@runCatching null

            val rotation = context.contentResolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f

            val maxDim = maxOf(decoded.width, decoded.height)
            val scale = if (maxDim > maxSide) maxSide.toFloat() / maxDim else 1f
            val matrix = Matrix().apply {
                postScale(scale, scale)
                if (rotation != 0f) postRotate(rotation)
            }
            val processed = if (rotation != 0f || scale < 1f) {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else {
                decoded
            }

            for (quality in intArrayOf(72, 60, 48, 36)) {
                val out = ByteArrayOutputStream()
                processed.compress(Bitmap.CompressFormat.JPEG, quality, out)
                val base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                if (base64.length <= MAX_PHOTO_BASE64_CHARS) return@runCatching base64
            }
            null
        }.getOrNull()
    }

    fun decodeToImageBitmap(base64: String?): ImageBitmap? {
        if (base64.isNullOrBlank()) return null
        return runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    /** 카메라 촬영용 FileProvider content:// URI (cache/photos/cam_*.jpg) */
    fun createCameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "photos").apply { mkdirs() }
        val file = File(dir, "cam_${System.currentTimeMillis()}.jpg")
        val authority = context.packageName + ".fileprovider"
        return FileProvider.getUriForFile(context, authority, file)
    }
}
