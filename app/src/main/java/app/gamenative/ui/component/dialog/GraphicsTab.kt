package app.gamenative.ui.component.dialog

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import app.gamenative.ui.component.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.display.GamescopeSettings
import app.gamenative.display.GamescopeExperiment
import app.gamenative.display.GamescopePayload
import app.gamenative.externaldisplay.findGamePresentationDisplay
import app.gamenative.ui.component.settings.SettingsListDropdown
import app.gamenative.ui.component.settings.SettingsListDropdownSearchable
import app.gamenative.ui.component.settings.SettingsMenuLink
import app.gamenative.ui.component.settings.SettingsMultiListDropdown
import app.gamenative.ui.theme.settingsTileColors
import app.gamenative.ui.screen.library.graphicsDriverDisplayName
import app.gamenative.ui.theme.settingsTileColorsAlt
import app.gamenative.utils.LsfgVkManager
import com.alorma.compose.settings.ui.SettingsGroup
import app.gamenative.ui.component.settings.SettingsSwitch
import com.winlator.contents.ContentProfile
import com.winlator.container.Container
import com.winlator.container.ContainerData
import com.winlator.core.DefaultVersion
import com.winlator.core.KeyValueSet
import com.winlator.core.StringUtils
import kotlin.math.roundToInt

@Composable
fun GraphicsTabContent(state: ContainerConfigState, default: Boolean = false) {
    val config = state.config.value
    val bionic = config.containerVariant.equals(Container.BIONIC, ignoreCase = true)
    SettingsGroup {
        if (bionic) {
            // Bionic: Graphics Driver (Wrapper/Wrapper-v2)
            SettingsListDropdown(
                colors = settingsTileColors(),
                title = { Text(text = stringResource(R.string.graphics_driver)) },
                value = state.bionicDriverIndex.value,
                items = state.bionicGraphicsDrivers.map(::graphicsDriverDisplayName),
                onItemSelected = { idx ->
                    state.bionicDriverIndex.value = idx
                    state.config.value = config.copy(graphicsDriver = StringUtils.parseIdentifier(state.bionicGraphicsDrivers[idx]))
                },
            )
            // Bionic: Graphics Driver Version (stored in graphicsDriverConfig.version; list from manifest + installed)
            SettingsListDropdownSearchable(
                colors = settingsTileColors(),
                title = { Text(text = stringResource(R.string.graphics_driver_version)) },
                value = state.wrapperVersionIndex.value.coerceIn(0, (state.wrapperOptions.labels.size - 1).coerceAtLeast(0)),
                items = state.wrapperOptions.labels,
                itemMuted = state.wrapperOptions.muted,
                onItemSelected = { idx ->
                    val selectedId = state.wrapperOptions.ids.getOrNull(idx).orEmpty()
                    val isManifestNotInstalled = state.wrapperOptions.muted.getOrNull(idx) == true
                    val manifestEntry = state.wrapperManifestById[selectedId]
                    if (isManifestNotInstalled && manifestEntry != null) {
                        state.launchManifestDriverInstall(manifestEntry) {
                            val current = state.config.value
                            val cfg = KeyValueSet(current.graphicsDriverConfig)
                            cfg.put("version", selectedId)
                            state.config.value = current.copy(graphicsDriverConfig = cfg.toString())
                        }
                        return@SettingsListDropdownSearchable
                    }
                    state.wrapperVersionIndex.value = idx
                    val cfg = KeyValueSet(config.graphicsDriverConfig)
                    cfg.put("version", selectedId.ifEmpty { state.wrapperOptions.labels[idx] })
                    state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                },
            )
        } else {
            SettingsListDropdown(
                colors = settingsTileColors(),
                title = { Text(text = stringResource(R.string.graphics_driver)) },
                value = state.graphicsDriverIndex.value,
                items = state.graphicsDrivers.value,
                onItemSelected = {
                    state.graphicsDriverIndex.value = it
                    state.graphicsDriverVersionIndex.value = 0
                    val draft = state.config.value.copy(
                        graphicsDriver = StringUtils.parseIdentifier(state.graphicsDrivers.value[it]),
                        graphicsDriverVersion = "",
                    )
                    state.config.value = state.withCompatibleDxWrapper(draft)
                },
            )
            SettingsListDropdown(
                colors = settingsTileColors(),
                title = { Text(text = stringResource(R.string.graphics_driver_version)) },
                value = state.graphicsDriverVersionIndex.value,
                items = state.getVersionsForDriver(),
                onItemSelected = {
                    state.graphicsDriverVersionIndex.value = it
                    val selectedVersion = if (it == 0) "" else state.getVersionsForDriver()[it]
                    state.config.value = config.copy(graphicsDriverVersion = selectedVersion)
                },
            )
        }

        DxWrapperSection(state)
        if (bionic && Container.isGamescopeSupported(Build.VERSION.SDK_INT)) {
            GamescopeDisplaySettings(state)
        }
        if (!default) LsfgSection(state)

        ContainerAdvancedSettings(disclose = state.isPerContainer) {
            DisplayRendererSettings(state)
            if (bionic) {
                if (Container.isGamescopeSupported(Build.VERSION.SDK_INT) &&
                    !Container.isX11Display(config.containerVariant, config.displayServer)
                ) {
                    GamescopeExperimentalSettings(state)
                }
                if (state.isPerContainer && Build.VERSION.SDK_INT >= 28) {
                    if (config.wineVersion.contains("arm64ec", true)) {
                        SettingsSwitch(
                            colors = settingsTileColorsAlt(),
                            title = { Text(stringResource(R.string.hybrid_x64)) },
                            subtitle = { Text(stringResource(R.string.hybrid_x64_info)) },
                            state = config.hybridX64,
                            onCheckedChange = { state.config.value = state.config.value.copy(hybridX64 = it) },
                        )
                    }
                    val backends = listOf("off", "auto", "fsr3_gpu", "fsr4_1_lite_gpu", "sgsr2_gpu", "fsr4_1_lite_npu")
                    SettingsListDropdown(
                        colors = settingsTileColorsAlt(),
                        title = { Text("NeuralScale") },
                        items = listOf("Off", "Auto", "FSR 3 GPU", "FSR 4.1 Lite GPU", "SGSR 2 GPU", "FSR 4.1 Lite NPU"),
                        value = backends.indexOf(config.neuralScaleBackend).coerceAtLeast(0),
                        onItemSelected = { state.config.value = state.config.value.copy(neuralScaleBackend = backends[it]) },
                    )
                    SettingsSwitch(
                        colors = settingsTileColorsAlt(),
                        title = { Text(stringResource(R.string.fossilize_enabled)) },
                        subtitle = { Text(stringResource(R.string.fossilize_description)) },
                        state = config.fossilizeEnabled,
                        onCheckedChange = { state.config.value = state.config.value.copy(fossilizeEnabled = it) },
                    )
                }
                if (!default) {
                    SettingsMenuLink(
                        colors = settingsTileColorsAlt(),
                        title = { Text(stringResource(R.string.import_zip_from_device)) },
                        onClick = state.launchLocalDriverImport,
                    )
                }
                // Wrapper-gamenative only: BCn transcoder (CPU/GPU) and texture quality (low/high).
                // Both are stored in graphicsDriverConfig and turned into WRAPPER_* env vars on boot.
                if (config.graphicsDriver.equals("wrapper-gamenative", ignoreCase = true)) {
                    val transcoderValue = KeyValueSet(config.graphicsDriverConfig).get("transcoder", "cpu")
                    SettingsListDropdown(
                        colors = settingsTileColors(),
                        title = { Text(text = stringResource(R.string.transcoder)) },
                        value = if (transcoderValue.equals("gpu", ignoreCase = true)) 1 else 0,
                        items = listOf(
                            stringResource(R.string.transcoder_cpu),
                            stringResource(R.string.transcoder_gpu),
                        ),
                        onItemSelected = { idx ->
                            val cfg = KeyValueSet(config.graphicsDriverConfig)
                            cfg.put("transcoder", if (idx == 1) "gpu" else "cpu")
                            state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                        },
                    )
                    val qualityValue = KeyValueSet(config.graphicsDriverConfig).get("quality", "low")
                    SettingsListDropdown(
                        colors = settingsTileColors(),
                        title = { Text(text = stringResource(R.string.wrapper_quality)) },
                        value = if (qualityValue.equals("high", ignoreCase = true)) 1 else 0,
                        items = listOf(
                            stringResource(R.string.wrapper_quality_low),
                            stringResource(R.string.wrapper_quality_high),
                        ),
                        onItemSelected = { idx ->
                            val cfg = KeyValueSet(config.graphicsDriverConfig)
                            cfg.put("quality", if (idx == 1) "high" else "low")
                            state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                        },
                    )
                }
                // Bionic: Vulkan version reported by the wrapper to the guest (WRAPPER_VK_VERSION)
                run {
                    val vkVersions = listOf("1.1", "1.2", "1.3", "1.4")
                    val current = KeyValueSet(config.graphicsDriverConfig).get("vulkanVersion", "1.3")
                    SettingsListDropdown(
                        colors = settingsTileColors(),
                        title = { Text(text = stringResource(R.string.vulkan_version)) },
                        value = vkVersions.indexOf(current).coerceIn(0, vkVersions.size - 1),
                        items = vkVersions,
                        onItemSelected = { idx ->
                            val cfg = KeyValueSet(config.graphicsDriverConfig)
                            cfg.put("vulkanVersion", vkVersions[idx])
                            state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                        },
                    )
                }
                // Bionic: Exposed Vulkan Extensions (same UI as Vortek)
                SettingsMultiListDropdown(
                    colors = settingsTileColors(),
                    title = { Text(text = stringResource(R.string.exposed_vulkan_extensions)) },
                    values = state.exposedExtIndices.value,
                    items = state.gpuExtensions,
                    fallbackDisplay = "all",
                    onItemSelected = { idx ->
                        val current = state.exposedExtIndices.value
                        state.exposedExtIndices.value =
                            if (current.contains(idx)) current.filter { it != idx } else current + idx
                        val cfg = KeyValueSet(config.graphicsDriverConfig)
                        val allSelected = state.exposedExtIndices.value.size == state.gpuExtensions.size
                        if (allSelected) cfg.put("exposedDeviceExtensions", "all") else cfg.put(
                            "exposedDeviceExtensions",
                            state.exposedExtIndices.value.sorted().joinToString("|") { state.gpuExtensions[it] },
                        )
                        val blacklisted = if (allSelected) "" else
                            state.gpuExtensions.indices
                                .filter { it !in state.exposedExtIndices.value }
                                .sorted()
                                .joinToString(",") { state.gpuExtensions[it] }
                        cfg.put("blacklistedExtensions", blacklisted)
                        state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                    },
                )
                // Bionic: Max Device Memory (same as Vortek)
                run {
                    val memValues = listOf("0", "512", "1024", "2048", "4096")
                    val memLabels = listOf("0 MB", "512 MB", "1024 MB", "2048 MB", "4096 MB")
                    SettingsListDropdown(
                        colors = settingsTileColors(),
                        title = { Text(text = stringResource(R.string.max_device_memory)) },
                        value = state.maxDeviceMemoryIndex.value.coerceIn(0, memValues.lastIndex),
                        items = memLabels,
                        onItemSelected = { idx ->
                            state.maxDeviceMemoryIndex.value = idx
                            val cfg = KeyValueSet(config.graphicsDriverConfig)
                            cfg.put("maxDeviceMemory", memValues[idx])
                            state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                        },
                    )
                }
                // Bionic: Use Adrenotools Turnip
                SettingsSwitch(
                    colors = settingsTileColorsAlt(),
                    title = { Text(text = stringResource(R.string.use_adrenotools_turnip)) },
                    state = state.adrenotoolsTurnipChecked.value,
                    onCheckedChange = { checked ->
                        state.adrenotoolsTurnipChecked.value = checked
                        val cfg = KeyValueSet(config.graphicsDriverConfig)
                        cfg.put("adrenotoolsTurnip", if (checked) "1" else "0")
                        state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                    },
                )
                SettingsListDropdown(
                    colors = settingsTileColors(),
                    title = { Text(text = stringResource(R.string.present_modes)) },
                    value = state.presentModeIndex.value.coerceIn(0, state.presentModes.lastIndex.coerceAtLeast(0)),
                    items = state.presentModes,
                    onItemSelected = { idx ->
                        state.presentModeIndex.value = idx
                        val cfg = KeyValueSet(config.graphicsDriverConfig)
                        cfg.put("presentMode", state.presentModes[idx])
                        state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                    },
                )
                if (Container.isX11Display(config.containerVariant, config.displayServer)) {
                    SettingsListDropdown(
                        colors = settingsTileColors(),
                        title = { Text(text = stringResource(R.string.renderer_present_modes)) },
                        value = state.rendererPresentModeIndex.value.coerceIn(0, state.rendererPresentModes.lastIndex.coerceAtLeast(0)),
                        items = state.rendererPresentModes,
                        onItemSelected = { idx ->
                            state.rendererPresentModeIndex.value = idx
                            state.config.value = config.copy(rendererPresentMode = state.rendererPresentModes[idx])
                        },
                    )
                }
                SettingsListDropdown(
                    colors = settingsTileColors(),
                    title = { Text(text = stringResource(R.string.resource_type)) },
                    value = state.resourceTypeIndex.value.coerceIn(0, state.resourceTypes.lastIndex.coerceAtLeast(0)),
                    items = state.resourceTypes,
                    onItemSelected = { idx ->
                        state.resourceTypeIndex.value = idx
                        val cfg = KeyValueSet(config.graphicsDriverConfig)
                        cfg.put("resourceType", state.resourceTypes[idx])
                        state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                    },
                )
                SettingsListDropdown(
                    colors = settingsTileColors(),
                    title = { Text(text = stringResource(R.string.bcn_emulation)) },
                    value = state.bcnEmulationIndex.value.coerceIn(0, state.bcnEmulationEntries.lastIndex.coerceAtLeast(0)),
                    items = state.bcnEmulationEntries,
                    onItemSelected = { idx ->
                        state.bcnEmulationIndex.value = idx
                        val cfg = KeyValueSet(config.graphicsDriverConfig)
                        cfg.put("bcnEmulation", state.bcnEmulationEntries[idx])
                        state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                    },
                )
                SettingsListDropdown(
                    colors = settingsTileColors(),
                    title = { Text(text = stringResource(R.string.bcn_emulation_type)) },
                    value = state.bcnEmulationTypeIndex.value.coerceIn(0, state.bcnEmulationTypeEntries.lastIndex.coerceAtLeast(0)),
                    items = state.bcnEmulationTypeEntries,
                    onItemSelected = { i ->
                        state.bcnEmulationTypeIndex.value = i
                        val cfg = KeyValueSet(config.graphicsDriverConfig)
                        cfg.put("bcnEmulationType", state.bcnEmulationTypeEntries[i])
                        state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                    },
                )
                // Sharpness (vkBasalt)
                SettingsListDropdown(
                    colors = settingsTileColors(),
                    title = { Text(text = stringResource(R.string.sharpness_effect)) },
                    value = state.sharpnessEffectIndex.value.coerceIn(0, state.sharpnessEffects.lastIndex.coerceAtLeast(0)),
                    items = state.sharpnessDisplayItems,
                    onItemSelected = { idx ->
                        state.sharpnessEffectIndex.value = idx
                        state.config.value = config.copy(sharpnessEffect = state.sharpnessEffects[idx])
                    },
                )
                val selectedBoost = state.sharpnessEffects
                    .getOrNull(state.sharpnessEffectIndex.value)
                    ?.equals("None", ignoreCase = true)
                    ?.not() ?: false
                if (selectedBoost) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(text = stringResource(R.string.sharpness_level))
                        Slider(
                            value = state.sharpnessLevel.value.toFloat(),
                            onValueChange = { newValue ->
                                val clamped = newValue.roundToInt().coerceIn(0, 100)
                                state.sharpnessLevel.value = clamped
                                state.config.value = config.copy(sharpnessLevel = clamped)
                            },
                            valueRange = 0f..100f,
                        )
                        Text(text = "${state.sharpnessLevel.value}%")
                    }
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(text = stringResource(R.string.sharpness_denoise))
                        Slider(
                            value = state.sharpnessDenoise.value.toFloat(),
                            onValueChange = { newValue ->
                                val clamped = newValue.roundToInt().coerceIn(0, 100)
                                state.sharpnessDenoise.value = clamped
                                state.config.value = config.copy(sharpnessDenoise = clamped)
                            },
                            valueRange = 0f..100f,
                        )
                        Text(text = "${state.sharpnessDenoise.value}%")
                    }
                }
            } else {
                // Vortek/Adreno specific settings
                run {
                    val driverType = StringUtils.parseIdentifier(state.graphicsDrivers.value.getOrNull(state.graphicsDriverIndex.value).orEmpty())
                    val isVortekLike = config.containerVariant.equals(Container.GLIBC) && (driverType == "vortek" || driverType == "adreno" || driverType == "sd-8-elite")
                    if (isVortekLike) {
                        val vkVersions = listOf("1.0", "1.1", "1.2", "1.3", "1.4")
                        SettingsListDropdown(
                            colors = settingsTileColors(),
                            title = { Text(text = stringResource(R.string.vulkan_version)) },
                            value = state.vkMaxVersionIndex.value.coerceIn(0, vkVersions.size - 1),
                            items = vkVersions,
                            onItemSelected = { idx ->
                                state.vkMaxVersionIndex.value = idx
                                val cfg = KeyValueSet(config.graphicsDriverConfig)
                                cfg.put("vkMaxVersion", vkVersions[idx])
                                state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                            },
                        )
                        SettingsMultiListDropdown(
                            colors = settingsTileColors(),
                            title = { Text(text = stringResource(R.string.exposed_vulkan_extensions)) },
                            values = state.exposedExtIndices.value,
                            items = state.gpuExtensions,
                            fallbackDisplay = "all",
                            onItemSelected = { idx ->
                                val current = state.exposedExtIndices.value
                                state.exposedExtIndices.value =
                                    if (current.contains(idx)) current.filter { it != idx } else current + idx
                                val cfg = KeyValueSet(config.graphicsDriverConfig)
                                val allSelected = state.exposedExtIndices.value.size == state.gpuExtensions.size
                                if (allSelected) cfg.put("exposedDeviceExtensions", "all") else cfg.put(
                                    "exposedDeviceExtensions",
                                    state.exposedExtIndices.value.sorted().joinToString("|") { state.gpuExtensions[it] },
                                )
                                val blacklisted = if (allSelected) "" else
                                    state.gpuExtensions.indices
                                        .filter { it !in state.exposedExtIndices.value }
                                        .sorted()
                                        .joinToString(",") { state.gpuExtensions[it] }
                                cfg.put("blacklistedExtensions", blacklisted)
                                state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                            },
                        )
                        val imageSizes = listOf("64", "128", "256", "512", "1024")
                        val imageLabels = listOf("64", "128", "256", "512", "1024").map { "$it MB" }
                        SettingsListDropdown(
                            colors = settingsTileColors(),
                            title = { Text(text = stringResource(R.string.image_cache_size)) },
                            value = state.imageCacheIndex.value.coerceIn(0, imageSizes.lastIndex),
                            items = imageLabels,
                            onItemSelected = { idx ->
                                state.imageCacheIndex.value = idx
                                val cfg = KeyValueSet(config.graphicsDriverConfig)
                                cfg.put("imageCacheSize", imageSizes[idx])
                                state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                            },
                        )
                        val memValues = listOf("0", "512", "1024", "2048", "4096")
                        val memLabels = listOf("0 MB", "512 MB", "1024 MB", "2048 MB", "4096 MB")
                        SettingsListDropdown(
                            colors = settingsTileColors(),
                            title = { Text(text = stringResource(R.string.max_device_memory)) },
                            value = state.maxDeviceMemoryIndex.value.coerceIn(0, memValues.lastIndex),
                            items = memLabels,
                            onItemSelected = { idx ->
                                state.maxDeviceMemoryIndex.value = idx
                                val cfg = KeyValueSet(config.graphicsDriverConfig)
                                cfg.put("maxDeviceMemory", memValues[idx])
                                state.config.value = config.copy(graphicsDriverConfig = cfg.toString())
                            },
                        )
                    }
                }
            }
            SettingsSwitch(
                colors = settingsTileColorsAlt(),
                title = { Text(text = stringResource(R.string.use_dri3)) },
                subtitle = { Text(text = stringResource(R.string.use_dri3_description)) },
                state = config.useDRI3,
                onCheckedChange = {
                    state.config.value = config.copy(useDRI3 = it)
                },
            )
        }
    }
}

@Composable
private fun GamescopeDisplaySettings(state: ContainerConfigState) {
    val config = state.config.value
    val servers = listOf(Container.DISPLAY_SERVER_X11, Container.DISPLAY_SERVER_GAMESCOPE)
    SettingsListDropdown(
        colors = settingsTileColors(),
        title = { Text(stringResource(R.string.display_server)) },
        value = servers.indexOf(config.displayServer).coerceAtLeast(0),
        items = listOf(stringResource(R.string.display_server_x11), stringResource(R.string.display_server_gamescope)),
        onItemSelected = { index -> state.config.value = state.config.value.copy(displayServer = servers[index]) },
    )
    if (Container.isX11Display(config.containerVariant, config.displayServer)) return
    val resolutions = stringArrayResource(R.array.screen_size_entries).drop(1).reversed()
    val resolutionValues = listOf(
        GamescopeSettings.OUTPUT_RESOLUTION_OFF,
        GamescopeSettings.OUTPUT_RESOLUTION_DEVICE,
    ) + resolutions.map { it.substringBefore(' ') }
    SettingsListDropdown(
        colors = settingsTileColors(),
        title = { Text(stringResource(R.string.gamescope_output_resolution)) },
        value = resolutionValues.indexOf(config.gamescopeOutputResolution).coerceAtLeast(0),
        items = listOf(
            stringResource(R.string.disabled),
            stringResource(R.string.gamescope_output_resolution_device),
        ) + resolutions,
        onItemSelected = { index ->
            state.config.value = state.config.value.copy(gamescopeOutputResolution = resolutionValues[index])
        },
    )

    val targetDisplay = if (config.externalDisplaySwap) findGamePresentationDisplay(LocalContext.current) else null
    if (GamescopeSettings.hdrCapabilities(targetDisplay) != null) {
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            title = { Text(stringResource(R.string.gamescope_hdr)) },
            state = config.hdrEnabled,
            onCheckedChange = { state.config.value = state.config.value.copy(hdrEnabled = it) },
        )
    }
}

@Composable
private fun GamescopeExperimentalSettings(state: ContainerConfigState) {
    val config = state.config.value
    if (state.isPerContainer) {
        val context = LocalContext.current
        val experiment by produceState<GamescopeExperiment?>(null, context) {
            value = GamescopePayload.availableExperiment(context)
        }
        experiment?.let { mode ->
            SettingsSwitch(
                colors = settingsTileColorsAlt(),
                title = { Text(stringResource(R.string.gamescope_experimental)) },
                subtitle = {
                    Text(stringResource(
                        if (mode == GamescopeExperiment.GL) R.string.gamescope_experimental_gl_description
                        else R.string.gamescope_experimental_cap_description,
                    ))
                },
                state = config.gamescopeExperimental,
                onCheckedChange = { state.config.value = state.config.value.copy(gamescopeExperimental = it) },
            )
        }
    }
}

@Composable
private fun DisplayRendererSettings(state: ContainerConfigState) {
    val config = state.config.value
    if (Container.isX11Display(config.containerVariant, config.displayServer)) {
        SettingsListDropdown(
            colors = settingsTileColorsAlt(),
            title = { Text(text = stringResource(R.string.display_renderer)) },
            value = state.displayRendererIndex.value,
            items = state.displayRenderers,
            onItemSelected = {
                state.displayRendererIndex.value = it
                state.config.value = config.copy(displayRenderer = StringUtils.parseIdentifier(state.displayRenderers[it]))
            },
        )
        // Show color correction toggle only for ASurfaceRenderer (SurfaceFlinger)
        if (StringUtils.parseIdentifier(state.displayRenderers.getOrNull(state.displayRendererIndex.value).orEmpty()) == "surfaceflinger") {
            SettingsSwitch(
                colors = settingsTileColorsAlt(),
                title = { Text(text = stringResource(R.string.sf_compat_mode)) },
                subtitle = { Text(text = stringResource(R.string.sf_compat_mode_description)) },
                state = config.sfCompatMode,
                onCheckedChange = {
                    state.config.value = config.copy(sfCompatMode = it)
                },
            )
        }
    }
}

internal fun dxvkSelectionIndex(ids: List<String>, version: String): Int {
    val normalized = StringUtils.parseIdentifier(version)
    val configured = ids.indexOfFirst { StringUtils.parseIdentifier(it) == normalized }
    if (configured >= 0) return configured
    val default = StringUtils.parseIdentifier(DefaultVersion.DXVK)
    return ids.indexOfFirst { StringUtils.parseIdentifier(it) == default }.coerceAtLeast(0)
}

private fun KeyValueSet.setDxvkVersion(version: String) {
    put("version", version)
    put("async", if (version.contains("async", ignoreCase = true)) "1" else "0")
    put("asyncCache", if (version.contains("gplasync", ignoreCase = true)) "1" else "0")
}

internal fun ContainerConfigState.withCompatibleDxWrapper(draft: ContainerData): ContainerData {
    val values = KeyValueSet(draft.dxwrapperConfig)
    val ids = currentDxvkContext(draft).ids
    val version = values.get("version")
    val fallback = ids.getOrNull(dxvkSelectionIndex(ids, version))
    if (!fallback.isNullOrEmpty() && StringUtils.parseIdentifier(fallback) != StringUtils.parseIdentifier(version)) {
        values.setDxvkVersion(fallback)
    }
    if (draft.dxwrapper == "vkd3d") {
        if (values.get("vkd3dVersion").isEmpty()) values.put("vkd3dVersion", vkd3dForcedVersion(draft))
        if (values.get("vkd3dFeatureLevel").isEmpty()) values.put("vkd3dFeatureLevel", "12_1")
    }
    return draft.copy(dxwrapperConfig = values.toString())
}

private fun ContainerConfigState.applyDxvkSelection(version: String) {
    val draft = config.value
    val values = KeyValueSet(draft.dxwrapperConfig).apply { setDxvkVersion(version) }
    config.value = draft.copy(dxwrapperConfig = values.toString())
}

@Composable
private fun DxWrapperSection(state: ContainerConfigState) {
    val config = state.config.value
    SettingsListDropdown(
        colors = settingsTileColors(),
        title = { Text(text = stringResource(R.string.dx_wrapper)) },
        value = state.dxWrapperIndex.value,
        items = state.dxWrappers,
        onItemSelected = {
            state.dxWrapperIndex.value = it
            val wrapper = StringUtils.parseIdentifier(state.dxWrappers[it])
            state.config.value = state.withCompatibleDxWrapper(state.config.value.copy(dxwrapper = wrapper))
        },
    )
    // DXVK Version Dropdown (always visible - allows configuration even when VKD3D is selected)
    run {
        val context = state.currentDxvkContext(config)
        val items = context.labels
        val itemIds = context.ids
        val itemMuted = context.muted
        SettingsListDropdown(
            colors = settingsTileColors(),
            title = { Text(text = stringResource(R.string.dxvk_version)) },
            value = state.dxvkVersionIndex.value.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
            items = items,
            itemMuted = itemMuted,
            onItemSelected = {
                state.dxvkVersionIndex.value = it
                val selectedId = itemIds.getOrNull(it).orEmpty()
                val isManifestNotInstalled = state.isBionicVariant && itemMuted?.getOrNull(it) == true
                val manifestEntry = if (state.isBionicVariant) state.dxvkManifestById[selectedId] else null
                if (isManifestNotInstalled && manifestEntry != null) {
                    state.launchManifestContentInstall(
                        manifestEntry,
                        ContentProfile.ContentType.CONTENT_TYPE_DXVK,
                    ) {
                        state.applyDxvkSelection(selectedId)
                    }
                    return@SettingsListDropdown
                }
                val version = selectedId.ifEmpty { StringUtils.parseIdentifier(items.getOrNull(it).orEmpty()) }
                state.applyDxvkSelection(version)
            },
        )
    }
    // VKD3D Version UI (visible only when VKD3D selected)
    run {
        val isVKD3D = StringUtils.parseIdentifier(state.dxWrappers.getOrNull(state.dxWrapperIndex.value).orEmpty()) == "vkd3d"
        if (isVKD3D) {
            val label = "VKD3D Version"
            val availableVersions = if (state.isBionicVariant) state.vkd3dOptions.labels else state.vkd3dVersionsBase
            val availableIds = if (state.isBionicVariant) state.vkd3dOptions.ids else state.vkd3dVersionsBase
            val availableMuted = if (state.isBionicVariant) state.vkd3dOptions.muted else null
            val selectedVersion =
                KeyValueSet(config.dxwrapperConfig).get("vkd3dVersion").ifEmpty { state.vkd3dForcedVersion(config) }
            val selectedIndex = availableIds.indexOf(selectedVersion).coerceAtLeast(0)

            SettingsListDropdown(
                colors = settingsTileColors(),
                title = { Text(text = label) },
                value = selectedIndex,
                items = availableVersions,
                itemMuted = availableMuted,
                onItemSelected = { idx ->
                    val selectedId = availableIds.getOrNull(idx).orEmpty()
                    val isManifestNotInstalled = state.isBionicVariant && availableMuted?.getOrNull(idx) == true
                    val manifestEntry = if (state.isBionicVariant) state.vkd3dManifestById[selectedId] else null
                    if (isManifestNotInstalled && manifestEntry != null) {
                        state.launchManifestContentInstall(
                            manifestEntry,
                            ContentProfile.ContentType.CONTENT_TYPE_VKD3D,
                        ) {
                            val currentConfig = KeyValueSet(config.dxwrapperConfig)
                            currentConfig.put("vkd3dVersion", selectedId)
                            state.config.value = config.copy(dxwrapperConfig = currentConfig.toString())
                        }
                        return@SettingsListDropdown
                    }
                    val currentConfig = KeyValueSet(config.dxwrapperConfig)
                    currentConfig.put("vkd3dVersion", selectedId.ifEmpty { availableVersions.getOrNull(idx).orEmpty() })
                    state.config.value = config.copy(dxwrapperConfig = currentConfig.toString())
                },
            )

            val featureLevels = listOf("12_2", "12_1", "12_0", "11_1", "11_0")
            val cfg = KeyValueSet(config.dxwrapperConfig)
            val currentLevel = cfg.get("vkd3dFeatureLevel", "12_1")
            val currentLevelIndex = featureLevels.indexOf(currentLevel).coerceAtLeast(0)
            SettingsListDropdown(
                colors = settingsTileColors(),
                title = { Text(text = stringResource(R.string.vkd3d_feature_level)) },
                value = currentLevelIndex,
                items = featureLevels,
                onItemSelected = {
                    val selected = featureLevels[it]
                    val currentConfig = KeyValueSet(config.dxwrapperConfig)
                    currentConfig.put("vkd3dFeatureLevel", selected)
                    state.config.value = config.copy(dxwrapperConfig = currentConfig.toString())
                },
            )
        }
    }
}

@Composable
private fun LsfgSection(state: ContainerConfigState) {
    val config = state.config.value
    val lsfgSupported = config.containerVariant.equals(Container.BIONIC, ignoreCase = true)
    if (!lsfgSupported) return

    var dllAvailable by rememberSaveable { mutableStateOf(LsfgVkManager.isDllAvailable()) }
    val ownsApp = LsfgVkManager.ownsLosslessScaling()

    SettingsGroup {
        when {
            dllAvailable -> {
                // State 1: DLL found — toggle works normally
                SettingsSwitch(
                    colors = settingsTileColorsAlt(),
                    title = { Text(text = stringResource(R.string.lsfg_enable)) },
                    subtitle = { Text(text = stringResource(R.string.lsfg_description)) },
                    state = config.lsfgEnabled,
                    onCheckedChange = {
                        state.config.value = if (it) {
                            config.copy(lsfgEnabled = true)
                        } else {
                            config.copy(lsfgEnabled = false)
                        }
                    },
                )
            }
            ownsApp -> {
                // State 2: User owns Lossless Scaling but hasn't installed it yet
                SettingsSwitch(
                    colors = settingsTileColorsAlt(),
                    title = { Text(text = stringResource(R.string.lsfg_enable)) },
                    subtitle = { Text(text = stringResource(R.string.lsfg_install_prompt)) },
                    state = false,
                    onCheckedChange = {
                        state.launchSteamAppDownload(
                            LsfgVkManager.LOSSLESS_SCALING_APP_ID,
                            "Lossless Scaling",
                        ) {
                            dllAvailable = LsfgVkManager.isDllAvailable()
                            if (dllAvailable) {
                                state.config.value = state.config.value.copy(lsfgEnabled = true)
                            }
                        }
                    },
                )
            }
            else -> {
                // State 3: User doesn't own Lossless Scaling
                SettingsSwitch(
                    colors = settingsTileColorsAlt(),
                    title = { Text(text = stringResource(R.string.lsfg_enable)) },
                    subtitle = { Text(text = stringResource(R.string.lsfg_not_in_library)) },
                    state = false,
                    onCheckedChange = {},
                )
            }
        }
    }
}
