package com.sarim.frameoverlay

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sarim.frameoverlay.generation.ApiKeyVault
import com.sarim.frameoverlay.generation.ArtworkGenerationProviderKind
import com.sarim.frameoverlay.generation.ArtworkGenerationRouter
import com.sarim.frameoverlay.generation.CharacterCreationPipeline
import com.sarim.frameoverlay.generation.CharacterDesignSpec
import com.sarim.frameoverlay.generation.CharacterIdentityStore
import com.sarim.frameoverlay.generation.CloudGeminiImageProvider
import com.sarim.frameoverlay.generation.CloudOpenAiImageProvider
import com.sarim.frameoverlay.generation.CloudOpenRouterImageProvider
import com.sarim.frameoverlay.generation.EnvironmentCreationPipeline
import com.sarim.frameoverlay.generation.EnvironmentDesignSpec
import com.sarim.frameoverlay.generation.EnvironmentLayerRole
import com.sarim.frameoverlay.generation.EnvironmentLayerSpec
import com.sarim.frameoverlay.generation.EnvironmentLibraryStore
import com.sarim.frameoverlay.generation.EnvironmentMotionType
import com.sarim.frameoverlay.generation.FrameByFrameCelMaterializer
import com.sarim.frameoverlay.generation.LocalOnDeviceGenerationProvider
import com.sarim.frameoverlay.generation.ProceduralAtmosphereProvider
import com.sarim.frameoverlay.generation.PropSpec
import com.sarim.frameoverlay.generation.SharedPrefsGenerationConsentStore
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.pipeline.AnimationActionPlanner
import com.sarim.frameoverlay.pipeline.TimingCadence
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Legacy cloud image-generation UI retained temporarily for migration compatibility.
 * It must not be mounted from the application UI: Sflip's approved production route is
 * local script interpretation and native procedural drawing, never generated image assets.
 */
@Deprecated("Cloud image-generation UI is retired. Use the local script-to-native-drawing workflow.")
@Composable
internal fun NativeAiStudioCard(
    fps: Int,
    stage: AnimationStage,
    cadence: TimingCadence,
    activePlan: AnimationProductionPlan?,
    onPlanReady: (AnimationProductionPlan) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val consentStore = remember(context) { SharedPrefsGenerationConsentStore(context) }
    val keyVault = remember(context) { ApiKeyVault(context) }
    val charStore = remember(context) { CharacterIdentityStore(context) }
    val envStore = remember(context) { EnvironmentLibraryStore(context) }

    var selectedProvider by remember { mutableStateOf(ArtworkGenerationProviderKind.CLOUD_GEMINI) }
    var apiKeyInput by remember(selectedProvider) { mutableStateOf(keyVault.getApiKey(selectedProvider).orEmpty()) }
    var consented by remember(selectedProvider) { mutableStateOf(consentStore.getConsent(selectedProvider).consented) }
    var allowRefUpload by remember(selectedProvider) {
        mutableStateOf(consentStore.getConsent(selectedProvider).allowReferenceImageUpload)
    }

    var storyBrief by remember {
        mutableStateOf(
            "A young anime scientist with messy black hair, an off-white lab coat, and a blue shirt enters a magical forest, walks towards a glowing flower, kneels down, examines it, becomes surprised, and gently touches it.",
        )
    }
    var charName by remember { mutableStateOf("Ren") }
    var charHair by remember { mutableStateOf("messy black hair with loose bangs") }
    var charOutfit by remember { mutableStateOf("off-white lab coat over a cobalt blue shirt") }
    var envName by remember { mutableStateOf("Magical Bioluminescent Forest") }

    var savedCharacters by remember { mutableStateOf(charStore.listAll()) }
    var savedEnvironments by remember { mutableStateOf(envStore.listAll()) }
    var statusText by remember { mutableStateOf("Offline native editor ready. Optional AI artwork generation requires explicit consent.") }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun buildRouter(): ArtworkGenerationRouter = ArtworkGenerationRouter(
        context = context,
        providers = listOf(
            CloudGeminiImageProvider({ keyVault.getApiKey(ArtworkGenerationProviderKind.CLOUD_GEMINI) }, consentStore),
            CloudOpenAiImageProvider({ keyVault.getApiKey(ArtworkGenerationProviderKind.CLOUD_OPENAI) }, consentStore),
            CloudOpenRouterImageProvider({ keyVault.getApiKey(ArtworkGenerationProviderKind.CLOUD_OPENROUTER) }, consentStore),
            LocalOnDeviceGenerationProvider(context),
            ProceduralAtmosphereProvider(),
        ),
    )

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Text-to-Original-2D-Animation Studio", style = MaterialTheme.typography.titleMedium)
            Text(
                "Create original characters, layered environments, and reference-conditioned animation cels. Core drawing & timeline editing always work offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    ArtworkGenerationProviderKind.CLOUD_GEMINI to "Gemini",
                    ArtworkGenerationProviderKind.CLOUD_OPENAI to "OpenAI",
                    ArtworkGenerationProviderKind.CLOUD_OPENROUTER to "OpenRouter",
                    ArtworkGenerationProviderKind.LOCAL_ON_DEVICE to "Local",
                    ArtworkGenerationProviderKind.PROCEDURAL_RASTER to "Procedural",
                ).forEach { (kind, label) ->
                    FilterChip(
                        selected = selectedProvider == kind,
                        onClick = { selectedProvider = kind },
                        label = { Text(label) },
                    )
                }
            }

            if (selectedProvider.name.startsWith("CLOUD_")) {
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("${selectedProvider.name.removePrefix("CLOUD_")} API Key (Keystore AES-256)") },
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            keyVault.saveApiKey(selectedProvider, apiKeyInput)
                            Toast.makeText(context, "Encrypted API key saved.", Toast.LENGTH_SHORT).show()
                        },
                    ) { Text("Save Key") }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            keyVault.clearApiKey(selectedProvider)
                            apiKeyInput = ""
                            Toast.makeText(context, "API key cleared.", Toast.LENGTH_SHORT).show()
                        },
                    ) { Text("Clear Key") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Consent to cloud prompt generation", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = consented,
                        onCheckedChange = { checked ->
                            consented = checked
                            if (!checked) allowRefUpload = false
                            consentStore.setConsent(selectedProvider, consented, allowRefUpload)
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Consent to reference-image upload (consistency)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = allowRefUpload,
                        enabled = consented,
                        onCheckedChange = { checked ->
                            allowRefUpload = checked
                            consentStore.setConsent(selectedProvider, consented, allowRefUpload)
                        },
                    )
                }
            }

            OutlinedTextField(
                value = storyBrief,
                onValueChange = { storyBrief = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Animation Story Brief") },
                minLines = 2,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = charName,
                    onValueChange = { charName = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Character") },
                )
                OutlinedTextField(
                    value = envName,
                    onValueChange = { envName = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Environment") },
                )
            }
            OutlinedTextField(
                value = charHair,
                onValueChange = { charHair = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Hair & Silhouette") },
            )
            OutlinedTextField(
                value = charOutfit,
                onValueChange = { charOutfit = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Clothing & Palette") },
            )

            Text(
                "Libraries: ${savedCharacters.size} character kit(s) • ${savedEnvironments.size} environment kit(s)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = activeJob == null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val safeId = charName.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "character-1" }
                        activeJob = scope.launch {
                            statusText = "Generating reference-conditioned character sheets for $charName..."
                            val res = CharacterCreationPipeline.createCharacter(
                                spec = CharacterDesignSpec(
                                    id = safeId,
                                    name = charName.trim().ifEmpty { "Character" },
                                    hair = charHair.trim().ifEmpty { "expressive anime hair" },
                                    facialFeatures = "expressive anime eyes and clean linework",
                                    clothing = charOutfit.trim().ifEmpty { "distinctive everyday outfit" },
                                ),
                                providerKind = selectedProvider,
                                router = buildRouter(),
                                store = charStore,
                                stageSizePx = 768,
                            ) { done, total, sheet ->
                                statusText = "Character sheets: $done/$total (${sheet.name.lowercase().replace('_', ' ')})"
                            }
                            activeJob = null
                            res.onSuccess {
                                savedCharacters = charStore.listAll()
                                statusText = "Character '${it.spec.name}' saved (${it.assets.size} sheets, ${it.paletteSwatches.size} palette swatches)."
                            }.onFailure { err ->
                                statusText = "Character creation stopped: ${err.message}"
                            }
                        }
                    },
                ) { Text("1. Create Character") }

                OutlinedButton(
                    enabled = activeJob == null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val safeId = envName.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "env-1" }
                        activeJob = scope.launch {
                            statusText = "Generating layered environment '$envName'..."
                            val res = EnvironmentCreationPipeline.createEnvironment(
                                spec = EnvironmentDesignSpec(
                                    id = safeId,
                                    name = envName.trim().ifEmpty { "Scene Environment" },
                                    layers = listOf(
                                        EnvironmentLayerSpec("sky", "Sky Backdrop", EnvironmentLayerRole.SKY, 0, "$envName sky", false, EnvironmentMotionType.CLOUD_DRIFT),
                                        EnvironmentLayerSpec("foliage", "Midground Foliage", EnvironmentLayerRole.TREES_FOLIAGE, 1, "$envName trees and swaying foliage", true, EnvironmentMotionType.WIND_SWAY),
                                        EnvironmentLayerSpec("ground", "Ground Plane", EnvironmentLayerRole.GROUND, 2, "$envName ground path", true, EnvironmentMotionType.STATIC),
                                        EnvironmentLayerSpec("atmo", "Atmosphere & Spores", EnvironmentLayerRole.LIGHTING_ATMOSPHERE, 3, "$envName glowing particles", true, EnvironmentMotionType.PARTICLE_FLOAT),
                                    ),
                                    props = listOf(
                                        PropSpec("hero-prop", "Focal Prop", "Key interactive story prop in $envName", interactive = true, motionType = EnvironmentMotionType.LIGHT_PULSE),
                                    ),
                                ),
                                providerKind = selectedProvider,
                                router = buildRouter(),
                                store = envStore,
                                widthPx = stage.widthPx.coerceIn(512, 1280),
                                heightPx = stage.heightPx.coerceIn(512, 1280),
                            ) { done, total, label ->
                                statusText = "Environment layers: $done/$total ($label)"
                            }
                            activeJob = null
                            res.onSuccess {
                                savedEnvironments = envStore.listAll()
                                statusText = "Environment '${it.spec.name}' saved (${it.layerAssets.size} layers, ${it.propAssets.size} props)."
                            }.onFailure { err ->
                                statusText = "Environment creation stopped: ${err.message}"
                            }
                        }
                    },
                ) { Text("2. Create Environment") }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = activeJob == null && savedCharacters.isNotEmpty() && savedEnvironments.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val charRec = savedCharacters.first()
                        val envRec = savedEnvironments.first()
                        activeJob = scope.launch {
                            statusText = "Planning action beats (walk/kneel/examine/reach) and materializing cels..."
                            val planned = AnimationActionPlanner.buildProductionPlan(
                                planId = "story-${System.currentTimeMillis()}",
                                title = "${charRec.spec.name} in ${envRec.spec.name}",
                                brief = storyBrief,
                                character = charRec,
                                environment = envRec,
                                fps = fps,
                                totalFrames = (fps * 4).coerceIn(24, 240),
                                stage = stage,
                                cadence = cadence,
                            )
                            onPlanReady(planned.plan)
                            val mat = FrameByFrameCelMaterializer.materializePendingCels(
                                context = context,
                                plan = planned.plan,
                                providerKind = selectedProvider,
                                router = buildRouter(),
                                characterStore = charStore,
                                environmentId = envRec.spec.id,
                                environmentStore = envStore,
                            ) { done, total, celId ->
                                statusText = "Materializing cels: $done/$total ($celId)"
                            }
                            onPlanReady(mat.updatedPlan)
                            activeJob = null
                            statusText = if (mat.allSucceeded) {
                                "Materialized ${mat.materializedCelIds.size} reference-conditioned cel(s). Ready for Native Pipeline & Studio!"
                            } else {
                                "Materialized ${mat.materializedCelIds.size} cel(s); ${mat.failedCels.size} failed (checkpoint saved for resume)."
                            }
                        }
                    },
                ) {
                    if (activeJob != null) {
                        CircularProgressIndicator(modifier = Modifier.height(18.dp))
                    } else {
                        Text("3. Plan & Materialize Cels")
                    }
                }
                if (activeJob != null) {
                    OutlinedButton(onClick = {
                        activeJob?.cancel()
                        activeJob = null
                        statusText = "Generation cancelled cleanly. Completed checkpoints preserved."
                    }) { Text("Cancel") }
                } else if (activePlan != null) {
                    OutlinedButton(
                        onClick = {
                            activeJob = scope.launch {
                                statusText = "Resuming pending cel materialization..."
                                val mat = FrameByFrameCelMaterializer.materializePendingCels(
                                    context = context,
                                    plan = activePlan,
                                    providerKind = selectedProvider,
                                    router = buildRouter(),
                                    characterStore = charStore,
                                    environmentId = savedEnvironments.firstOrNull()?.spec?.id,
                                    environmentStore = envStore,
                                ) { done, total, celId ->
                                    statusText = "Resuming cels: $done/$total ($celId)"
                                }
                                onPlanReady(mat.updatedPlan)
                                activeJob = null
                                statusText = "Resume pass finished: ${mat.materializedCelIds.size} materialized, ${mat.failedCels.size} remaining."
                            }
                        },
                    ) { Text("Resume Cels") }
                }
            }

            Text(
                statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
