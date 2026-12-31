package com.namwon.safetycheck.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.namwon.safetycheck.data.INSPECTION_PHOTO_MAX_SIDE_PX
import com.namwon.safetycheck.data.MAX_INSPECTION_PHOTO_BASE64_CHARS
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
    /**
     * v1.2.0 정기점검(블랙박스·사다리·소화기) 사진 — 긴 변 800px 이하 · 장당 Base64 300,000자(≈225KB) 이하.
     * 최대 2장 첨부해도 Firestore 문서 1MB 한도 안에 안전하게 들어갑니다.
     */
    fun loadAndCompressInspection(context: Context, uri: Uri): String? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream -> BitmapFactory.decodeStream(stream, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / sample > INSPECTION_PHOTO_MAX_SIDE_PX * 2 || bounds.outHeight / sample > INSPECTION_PHOTO_MAX_SIDE_PX * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream -> BitmapFactory.decodeStream(stream, null, opts) }
                ?: return@runCatching null
            val rotation = context.contentResolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            var side = INSPECTION_PHOTO_MAX_SIDE_PX
            var quality = 72
            repeat(12) {
                val maxDim = maxOf(decoded.width, decoded.height)
                val scale = if (maxDim > side) side.toFloat() / maxDim else 1f
                val matrix = Matrix().apply {
                    postScale(scale, scale)
                    if (rotation != 0f) postRotate(rotation)
                }
                val processed = if (rotation != 0f || scale < 1f) Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true) else decoded
                val out = ByteArrayOutputStream()
                processed.compress(Bitmap.CompressFormat.JPEG, quality, out)
                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                if (b64.length <= MAX_INSPECTION_PHOTO_BASE64_CHARS) return@runCatching b64
                quality -= 12
                if (quality < 35) { quality = 50; side = (side * 0.8f).toInt().coerceAtLeast(320) }
            }
            null
        }.getOrNull()
    }

    /** 사진을 기기에 저장 — Android 10+ 는 Pictures/호남안전ON (MediaStore), 8~9 는 앱 Pictures 폴더 */
    fun savePhotoToGallery(context: Context, base64: String, fileName: String): Boolean = runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/호남안전ON")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "호남안전ON").apply { mkdirs() }
            File(dir, fileName).writeBytes(bytes)
            true
        }
    }.getOrDefault(false)

    /** 사진 공유 시트 (카카오톡·드라이브 등) — cache/photos 에 써서 FileProvider URI 로 넘김 */
    fun sharePhoto(context: Context, base64: String, fileName: String) {
        runCatching {
            val dir = File(context.cacheDir, "photos").apply { mkdirs() }
            val file = File(dir, fileName)
            file.writeBytes(Base64.decode(base64, Base64.DEFAULT))
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "사진 공유").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(context, "사진을 공유하지 못했습니다.", Toast.LENGTH_SHORT).show() }
    }

}
