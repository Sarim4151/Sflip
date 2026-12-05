package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.BitmapFactory
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Binds user-provided or studio-authored raster artwork (PNG, JPEG, WebP) to pending cels in an
 * [AnimationProductionPlan] inside app-private `animation-assets/imported/<planId>/`.
 *
 * Records SHA-256 checksums, author/license provenance, and atomic plan checkpoints so partial
 * asset-binding sessions can resume safely. Sflip deliberately excludes AI image generation and
 * never substitutes synthetic or geometric placeholder pixels for missing artwork.
 */
object ProductionPlanArtworkMaterializer {
    private val SUPPORTED_MIME_TO_EXT = mapOf(
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/webp" to "webp",
    )

    /** Returns cels that still require user-imported or studio-drawn raster artwork. */
    fun pendingArtworkBriefs(plan: AnimationProductionPlan): List<AnimationCelPlan> =
        plan.cels.filter { it.assetId.isNullOrBlank() }

    /** Loads the last saved imported-artwork checkpoint for [planId], if present and valid. */
    fun loadCheckpointPlan(context: Context, planId: String): AnimationProductionPlan? {
        if (planId.isBlank()) return null
        val assetsRoot = File(context.applicationContext.filesDir, "animation-assets").canonicalFile
        val checkpointFile = File(assetsRoot, "imported/$planId/plan-checkpoint.json").canonicalFile
        if (!checkpointFile.path.startsWith(assetsRoot.path + File.separator) || !checkpointFile.isFile) {
            return null
        }
        return AnimationProductionPlanJsonParser.parse(checkpointFile.readText(Charsets.UTF_8))
    }

    fun bindUserImageToCel(
        context: Context,
        plan: AnimationProductionPlan,
        celId: String,
        sourceFile: File,
        mimeType: String = "image/png",
        author: String = "User-provided",
        license: String = "User-owned",
        writeCheckpoint: Boolean = true,
    ): AnimationProductionPlan {
        AnimationProductionPlanValidator.requireValid(plan)
        val cel = plan.cels.firstOrNull { it.id == celId }
            ?: throw IllegalArgumentException("Unknown cel ID: $celId")
        val normalizedMime = mimeType.trim().lowercase()
        val ext = SUPPORTED_MIME_TO_EXT[normalizedMime]
            ?: throw IllegalArgumentException("Unsupported image MIME type: $mimeType")
        require(sourceFile.isFile && sourceFile.length() > 0L) { "Source image file does not exist or is empty." }

        val assetsRoot = File(context.applicationContext.filesDir, "animation-assets").canonicalFile
        val assetId = uniqueSafeAssetId(plan, "imported-$celId")
        val relativePath = "imported/${plan.id}/$assetId.$ext"
        val destination = File(assetsRoot, relativePath).canonicalFile
        require(destination.path.startsWith(assetsRoot.path + File.separator)) {
            "Imported cel destination resolves outside app-private animation-assets."
        }
        writeVerifiedImageAtomically(destination, sourceFile.readBytes(), normalizedMime)
        val layerRole = plan.layers.firstOrNull { it.id == cel.layerId }?.role ?: "cel"
        val asset = AnimationAssetPlan(
            id = assetId,
            role = "imported-$layerRole-cel",
            mimeType = normalizedMime,
            origin = AnimationAssetOrigin.IMPORTED,
            relativePath = relativePath,
            author = author.trim().ifEmpty { "User-provided" },
            license = license.trim().ifEmpty { "Unverified" },
            sha256 = sha256(destination),
            referenceOnly = false,
            incorporated = false,
        )
        val updated = plan.copy(
            assets = plan.assets + asset,
            cels = plan.cels.map { if (it.id == celId) it.copy(assetId = assetId) else it },
        )
        AnimationProductionPlanValidator.requireValid(updated)
        if (writeCheckpoint) {
            val checkpointFile = File(assetsRoot, "imported/${plan.id}/plan-checkpoint.json").canonicalFile
            require(checkpointFile.path.startsWith(assetsRoot.path + File.separator)) {
                "Checkpoint file resolves outside app-private animation-assets."
            }
            writeTextAtomically(checkpointFile, AnimationProductionPlanJsonParser.toJson(updated).toString(2))
        }
        return updated
    }

    private fun uniqueSafeAssetId(plan: AnimationProductionPlan, candidateBase: String): String {
        val sanitized = candidateBase
            .replace(Regex("[^A-Za-z0-9._-]"), "-")
            .trim('-', '.', '_')
            .ifEmpty { "cel-asset" }
            .let { if (it.first().isLetterOrDigit()) it else "a$it" }
            .take(96)
        val existing = plan.assets.map { it.id }.toSet()
        if (sanitized !in existing) return sanitized
        var suffix = 2
        while ("$sanitized-$suffix" in existing) suffix++
        return "$sanitized-$suffix"
    }

    private fun writeVerifiedImageAtomically(destination: File, bytes: ByteArray, expectedMimeType: String) {
        require(bytes.isNotEmpty()) { "Image payload is empty." }
        require(hasValidRasterHeader(bytes, expectedMimeType)) {
            "Payload is not a valid decodable raster image."
        }
        destination.parentFile?.let { require(it.mkdirs() || it.isDirectory) }
        val temp = File(destination.parentFile, destination.name + ".tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Payload is not a valid decodable raster image."
            }
            if (!temp.renameTo(destination)) {
                temp.copyTo(destination, overwrite = true)
                temp.delete()
            }
        } catch (err: Throwable) {
            temp.delete()
            throw err
        }
    }

    private fun hasValidRasterHeader(bytes: ByteArray, mimeType: String): Boolean = when (mimeType) {
        "image/png" -> {
            val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            if (bytes.size < 24 || !bytes.sliceArray(0 until 8).contentEquals(pngSig)) {
                false
            } else {
                val ihdr = bytes[12] == 'I'.code.toByte() &&
                    bytes[13] == 'H'.code.toByte() &&
                    bytes[14] == 'D'.code.toByte() &&
                    bytes[15] == 'R'.code.toByte()
                val width = readBigEndianInt(bytes, 16)
                val height = readBigEndianInt(bytes, 20)
                ihdr && width > 0 && height > 0
            }
        }
        "image/jpeg" -> bytes.size >= 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        "image/webp" -> bytes.size >= 16 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        else -> false
    }

    private fun readBigEndianInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun writeTextAtomically(destination: File, content: String) {
        destination.parentFile?.let { require(it.mkdirs() || it.isDirectory) }
        val temp = File(destination.parentFile, destination.name + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!temp.renameTo(destination)) {
            temp.copyTo(destination, overwrite = true)
            temp.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
