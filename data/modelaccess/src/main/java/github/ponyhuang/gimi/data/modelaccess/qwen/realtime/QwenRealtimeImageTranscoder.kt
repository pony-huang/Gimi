package github.ponyhuang.gimi.data.modelaccess.qwen.realtime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import okio.ByteString.Companion.toByteString

/**
 * 千问 `Qwen-Omni-Realtime` Data 轨单张图片的编码与尺寸收敛工具。
 *
 * 官方限制（见 `input_image_buffer.append`）：
 * - 格式必须为 JPG / JPEG，最高分辨率不超过 1080p；
 * - 单张图片 Base64 编码后不得超过 256 KB，原始 JPEG 大小须控制在 190 KB 以内。
 *
 * 本类在 IO 线程将用户选中的图片缩放至长边 `<= 1080px` 并逐档降低 JPEG 质量（必要时二次缩放），
 * 若输入本身已经是合法的短小 JPEG 且无需依赖 Android Bitmap 解码（如纯 JVM 测试夹具），直接原样编码。
 */
internal object QwenRealtimeImageTranscoder {
    const val MAX_DIMENSION_PX = 1080
    const val MAX_JPEG_BYTES = 190 * 1024
    const val MAX_BASE64_BYTES = 256 * 1024

    fun encodeJpegBase64(rawBytes: ByteArray, mimeType: String?): String {
        require(rawBytes.isNotEmpty()) { "图片数据为空" }

        // 若输入本身已是 <= 190 KB 的 JPEG，优先尝试在 Android 环境下校验尺寸；纯 JVM 单测下 BitmapFactory 返回 null 时直接复用。
        val isJpeg = isJpegBytes(rawBytes) || mimeType.equals("image/jpeg", ignoreCase = true) ||
            mimeType.equals("image/jpg", ignoreCase = true)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds) }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            if (isJpeg && rawBytes.size <= MAX_JPEG_BYTES) {
                return rawBytes.toByteString().base64().also { encoded ->
                    check(encoded.length <= MAX_BASE64_BYTES) { "图片 Base64 超过 256 KB 限制" }
                }
            }
            throw IOException("无法解码图片附件以转换为千问 Realtime 支持的 JPEG 格式")
        }

        if (isJpeg &&
            rawBytes.size <= MAX_JPEG_BYTES &&
            maxOf(bounds.outWidth, bounds.outHeight) <= MAX_DIMENSION_PX
        ) {
            return rawBytes.toByteString().base64()
        }

        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > MAX_DIMENSION_PX * 2) {
            sampleSize *= 2
        }
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        var bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
            ?: throw IOException("解码图片附件失败")

        try {
            var maxSide = MAX_DIMENSION_PX
            while (true) {
                val currentMax = maxOf(bitmap.width, bitmap.height)
                if (currentMax > maxSide) {
                    val ratio = maxSide.toFloat() / currentMax.toFloat()
                    val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
                    val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
                    if (scaled !== bitmap) {
                        bitmap.recycle()
                        bitmap = scaled
                    }
                }
                for (quality in JPEG_QUALITY_STEPS) {
                    val out = ByteArrayOutputStream()
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) continue
                    val compressed = out.toByteArray()
                    if (compressed.size <= MAX_JPEG_BYTES) {
                        val base64 = compressed.toByteString().base64()
                        if (base64.length <= MAX_BASE64_BYTES) {
                            return base64
                        }
                    }
                }
                if (maxSide <= MIN_FALLBACK_DIMENSION_PX) {
                    throw IOException("图片压缩后仍超过千问 Realtime 190 KB 上限")
                }
                maxSide = (maxSide * 3) / 4
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun isJpegBytes(bytes: ByteArray): Boolean =
        bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()

    private const val MIN_FALLBACK_DIMENSION_PX = 360
    private val JPEG_QUALITY_STEPS = intArrayOf(85, 72, 58, 45, 32)
}
