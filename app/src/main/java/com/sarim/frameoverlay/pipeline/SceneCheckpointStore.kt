package com.sarim.frameoverlay.pipeline

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Discrete resumable stages in Sflip's native animation production pipeline. */
enum class ProductionPipelineStage {
    PLANNING,
    ASSET_BINDING,
    CEL_SCHEDULING,
    RIG_ASSEMBLY,
    PROJECT_IMPORT,
    CONTINUITY_QA,
    EXPORT_VERIFICATION,
}

enum class SceneCheckpointStatus {
    PENDING,
    COMPLETED,
    FAILED,
}

data class SceneCheckpointRecord(
    val sceneId: String,
    val segmentIndex: Int,
    val stage: ProductionPipelineStage,
    val status: SceneCheckpointStatus,
    val nativeProjectId: String? = null,
    val errorMessage: String? = null,
    val updatedAtEpochMs: Long,
)

data class ProductionCheckpointManifest(
    val planId: String,
    val scenes: Map<String, SceneCheckpointRecord>,
)

/**
 * Atomic per-scene checkpoint store under app-private `animation-assets/checkpoints/<planId>/`.
 * Guarantees that a failure in one scene never destroys already-completed scenes or their
 * persisted native project IDs and artwork bindings.
 */
class SceneCheckpointStore(context: Context) {
    private val checkpointsRoot = File(context.applicationContext.filesDir, "animation-assets/checkpoints").canonicalFile

    fun recordSceneStage(
        planId: String,
        record: SceneCheckpointRecord,
    ): ProductionCheckpointManifest {
        val current = load(planId) ?: ProductionCheckpointManifest(planId, emptyMap())
        val updated = current.copy(scenes = current.scenes + (record.sceneId to record))
        save(updated)
        return updated
    }

    fun load(planId: String): ProductionCheckpointManifest? {
        val file = checkpointFile(planId)
        if (!file.isFile) return null
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val scenesObj = root.optJSONObject("scenes") ?: JSONObject()
        val scenes = linkedMapOf<String, SceneCheckpointRecord>()
        val keys = scenesObj.keys()
        while (keys.hasNext()) {
            val sceneId = keys.next()
            val obj = scenesObj.getJSONObject(sceneId)
            scenes[sceneId] = SceneCheckpointRecord(
                sceneId = sceneId,
                segmentIndex = obj.optInt("segmentIndex", 0),
                stage = ProductionPipelineStage.valueOf(obj.getString("stage")),
                status = SceneCheckpointStatus.valueOf(obj.getString("status")),
                nativeProjectId = obj.optNullableString("nativeProjectId"),
                errorMessage = obj.optNullableString("errorMessage"),
                updatedAtEpochMs = obj.optLong("updatedAtEpochMs", 0L),
            )
        }
        return ProductionCheckpointManifest(
            planId = root.getString("planId"),
            scenes = scenes,
        )
    }

    fun completedSceneIds(planId: String): Set<String> =
        load(planId)?.scenes?.values
            ?.filter { it.status == SceneCheckpointStatus.COMPLETED }
            ?.mapTo(mutableSetOf()) { it.sceneId }
            .orEmpty()

    fun pendingOrFailedSceneIds(planId: String, allSceneIds: List<String>): List<String> {
        val completed = completedSceneIds(planId)
        return allSceneIds.filterNot { it in completed }
    }

    fun delete(planId: String) {
        val dir = checkpointFile(planId).parentFile ?: return
        if (dir.path.startsWith(checkpointsRoot.path + File.separator)) {
            dir.deleteRecursively()
        }
    }

    private fun save(manifest: ProductionCheckpointManifest) {
        val target = checkpointFile(manifest.planId)
        target.parentFile?.let { require(it.mkdirs() || it.isDirectory) }
        val scenesObj = JSONObject()
        manifest.scenes.forEach { (sceneId, rec) ->
            scenesObj.put(
                sceneId,
                JSONObject()
                    .put("segmentIndex", rec.segmentIndex)
                    .put("stage", rec.stage.name)
                    .put("status", rec.status.name)
                    .put("nativeProjectId", rec.nativeProjectId ?: JSONObject.NULL)
                    .put("errorMessage", rec.errorMessage ?: JSONObject.NULL)
                    .put("updatedAtEpochMs", rec.updatedAtEpochMs),
            )
        }
        val root = JSONObject()
            .put("schemaVersion", 1)
            .put("planId", manifest.planId)
            .put("scenes", scenesObj)
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(root.toString(2).toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun checkpointFile(planId: String): File {
        require(planId.isNotBlank() && planId.none { it == '/' || it == '\\' || it == '.' }) {
            "Unsafe checkpoint planId: '$planId'."
        }
        val file = File(checkpointsRoot, "$planId/pipeline-checkpoint.json").canonicalFile
        require(file.path.startsWith(checkpointsRoot.path + File.separator)) {
            "Checkpoint path resolves outside app-private checkpoints root."
        }
        return file
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}
