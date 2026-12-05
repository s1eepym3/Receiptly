package id.receiptly.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

object ReceiptImages {
    private const val MAX_BYTES = 25L * 1024 * 1024
    private const val MAX_SOURCE_PIXELS = 120_000_000L
    private const val MAX_STORED_DIMENSION = 2048

    fun captureDir(cacheDir: File): File = File(cacheDir, "capture").apply { mkdirs() }

    fun newCaptureFile(cacheDir: File): File = File(captureDir(cacheDir), "${newId()}.jpg")

    fun cleanupCaptureDir(cacheDir: File, keepFiles: Collection<File?> = emptyList(), minAgeMs: Long = 0L) {
        val dir = File(cacheDir, "capture")
        if (!dir.isDirectory) return
        val keepPaths = keepFiles.filterNotNull().map { it.absolutePath }.toSet()
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.absolutePath !in keepPaths) {
                if (minAgeMs <= 0L || now - file.lastModified() >= minAgeMs) {
                    file.delete()
                }
            }
        }
    }

    fun normalizeFromUri(context: Context, uri: Uri, cacheDir: File): File {
        val rawTemp = newCaptureFile(cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                rawTemp.outputStream().use { out ->
                    val buffer = ByteArray(65536)
                    var count = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        require(count <= MAX_BYTES) { "Ukuran gambar melebihi batas 25 MB." }
                        out.write(buffer, 0, n)
                    }
                }
            } ?: error("Gambar tidak dapat dibuka.")
            require(rawTemp.length() > 0L) { "File gambar kosong." }
            return normalizeFromFile(rawTemp, cacheDir, deleteSource = true)
        } catch (e: Exception) {
            rawTemp.delete()
            throw e
        }
    }

    fun normalizeFromFile(sourceFile: File, cacheDir: File, deleteSource: Boolean = true): File {
        require(sourceFile.isFile && sourceFile.length() > 0L) { "File gambar tidak ditemukan." }
        val exifOrientation = runCatching {
            ExifInterface(sourceFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Format gambar tidak didukung." }
        require(bounds.outWidth.toLong() * bounds.outHeight <= MAX_SOURCE_PIXELS) { "Resolusi gambar terlalu besar." }

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_STORED_DIMENSION) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts)
            ?: error("Gambar gagal didekode.")

        var oriented: Bitmap? = null
        val destFile = newCaptureFile(cacheDir)
        try {
            val matrix = exifMatrix(exifOrientation)
            val finalBitmap = if (!matrix.isIdentity) {
                oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                oriented
            } else {
                decoded
            }
            FileOutputStream(destFile).use { out ->
                require(finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) { "Gagal menyimpan gambar." }
            }
            if (deleteSource && sourceFile.absolutePath != destFile.absolutePath) {
                sourceFile.delete()
            }
            return destFile
        } catch (e: Exception) {
            destFile.delete()
            throw e
        } finally {
            if (oriented != null && oriented !== decoded) {
                oriented.recycle()
            }
            decoded.recycle()
        }
    }

    fun rotateJpeg90(sourceFile: File, cacheDir: File): File {
        require(sourceFile.isFile && sourceFile.length() > 0L) { "File gambar tidak ditemukan." }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Format gambar tidak valid." }

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_STORED_DIMENSION) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            sourceFile.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: error("Gambar gagal diputar.")

        var rotated: Bitmap? = null
        val destFile = newCaptureFile(cacheDir)
        try {
            val matrix = Matrix().apply { postRotate(90f) }
            rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            FileOutputStream(destFile).use { out ->
                require(rotated.compress(Bitmap.CompressFormat.JPEG, 90, out)) { "Gagal menyimpan rotasi gambar." }
            }
            if (sourceFile.absolutePath != destFile.absolutePath) {
                sourceFile.delete()
            }
            return destFile
        } catch (e: Exception) {
            destFile.delete()
            throw e
        } finally {
            if (rotated != null && rotated !== decoded) {
                rotated.recycle()
            }
            decoded.recycle()
        }
    }

    fun decodeBoundedBitmap(file: File, maxDimension: Int = 960): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        val exifOrientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = exifMatrix(exifOrientation)
        if (matrix.isIdentity) return decoded
        return try {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } catch (_: Exception) {
            decoded
        }
    }

    fun readImageDimensions(file: File): Pair<Int, Int>? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return bounds.outWidth to bounds.outHeight
    }

    private fun exifMatrix(orientation: Int): Matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                postRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                postRotate(270f)
                postScale(-1f, 1f)
            }
        }
    }
}
