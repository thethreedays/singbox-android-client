package io.github.thethreedays.singboxclient.subscription

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 二维码只在本机编解码，不把图像发给任何服务。ZXing 的 core 不依赖 Google Play。
 * 解码失败返回 null。相机帧由界面转成亮度再进来，这里不碰 Camera。
 */
object QrCodec {
    data class Grid(val size: Int, val dark: BooleanArray)

    fun encode(text: String): Grid {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1,
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val dark = BooleanArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                dark[y * matrix.width + x] = matrix.get(x, y)
            }
        }
        return Grid(matrix.width, dark)
    }

    fun decodeArgb(width: Int, height: Int, pixels: IntArray): String? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        return try {
            val source = RGBLuminanceSource(width, height, pixels)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            QRCodeReader().decode(bitmap, mapOf(DecodeHintType.CHARACTER_SET to "UTF-8")).text
        } catch (_: Exception) {
            null
        }
    }

    fun decodeLuminance(width: Int, height: Int, y: ByteArray): String? {
        if (y.size < width * height) return null
        val pixels = IntArray(width * height)
        for (index in pixels.indices) {
            val value = y[index].toInt() and 0xff
            pixels[index] = (0xff shl 24) or (value shl 16) or (value shl 8) or value
        }
        return decodeArgb(width, height, pixels)
    }

    /** 把二维码模块放大成黑白像素，给界面画，也给往返测试解码。 */
    fun toArgb(grid: Grid, scale: Int = 4, quiet: Int = 4): Pair<Int, IntArray> {
        val modules = grid.size + quiet * 2
        val size = modules * scale
        val pixels = IntArray(size * size) { 0xFFFFFFFF.toInt() }
        for (y in 0 until grid.size) {
            for (x in 0 until grid.size) {
                if (!grid.dark[y * grid.size + x]) continue
                val left = (x + quiet) * scale
                val top = (y + quiet) * scale
                for (dy in 0 until scale) {
                    val row = (top + dy) * size
                    for (dx in 0 until scale) pixels[row + left + dx] = 0xFF000000.toInt()
                }
            }
        }
        return size to pixels
    }
}
