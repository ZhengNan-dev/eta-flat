package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.CardGenerationSettings
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.OptionalModelPickerContent
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference

@Composable
internal fun CardGenerationSettingsScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val primaryProviderId by RuntimeConfigRepository.selectedProviderIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val primaryModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val settings by RuntimeConfigRepository.cardGenerationSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = CardGenerationSettings())

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    val pickerState = remember(providers, primaryProviderId, primaryModelId) {
        AgentModelPickerProjector.project(providers, primaryProviderId, primaryModelId)
    }
    val resolvedCustom = remember(providers, settings.modelId) {
        settings.modelId?.takeIf { it.isNotBlank() }?.let { id -> providers.enabledModel(id) }
    }
    val disabledTitle = stringResource(R.string.card_generation_settings_disabled)
    val disabledSubtitle = stringResource(R.string.card_generation_settings_disabled_hint)
    val modelSummary = resolvedCustom?.let { (provider, model) ->
        "${provider.name} / ${model.displayName}"
    } ?: disabledTitle

    val effectiveCapabilities = remember(providers, resolvedCustom) {
        resolvedCustom?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val effortOptions = remember(effectiveCapabilities) {
        val efforts = effectiveCapabilities?.selectableEfforts.orEmpty()
        listOf<ReasoningEffort?>(null) + efforts
    }
    val autoMinimalLabel = stringResource(R.string.card_generation_settings_reasoning_auto_minimal)
    val providerDefaultLabel = stringResource(R.string.card_generation_settings_reasoning_provider_default)
    val effortLabels = remember(effortOptions, autoMinimalLabel, providerDefaultLabel) {
        effortOptions.map { effort ->
            when (effort) {
                null -> autoMinimalLabel
                ReasoningEffort.DEFAULT -> providerDefaultLabel
                else -> effort.displayName
            }
        }
    }
    val selectedEffortIndex = remember(effortOptions, settings.reasoningEffort) {
        val current = settings.resolvedReasoningEffort
        effortOptions.indexOf(current).takeIf { it >= 0 } ?: 0
    }

    var showModelSheet by remember { mutableStateOf(false) }

    val onSelectModel: (String?) -> Unit = { modelId ->
        showModelSheet = false
        val cleanModelId = modelId?.takeIf { it.isNotBlank() }
        val nextTarget = cleanModelId?.let { providers.enabledModel(it) }
        val nextCapabilities = nextTarget?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        val currentEffort = settings.resolvedReasoningEffort
        val keepEffort = currentEffort != null &&
            nextCapabilities?.selectableEfforts?.contains(currentEffort) == true
        scope.launch {
            RuntimeConfigRepository.setCardGenerationSettings(
                settings.copy(
                    modelId = cleanModelId,
                    reasoningEffort = if (keepEffort) currentEffort.wireValue else null,
                ),
            )
        }
    }
    val onEffortChange: (Int) -> Unit = { index ->
        val chosen = effortOptions.getOrNull(index)
        scope.launch {
            RuntimeConfigRepository.setCardGenerationSettings(
                settings.copy(reasoningEffort = chosen?.wireValue),
            )
        }
    }

    val pageTitle = stringResource(R.string.card_generation_settings_title)
    val groupTitle = stringResource(R.string.card_generation_settings_group)
    val modelTitle = stringResource(R.string.card_generation_settings_model)
    val effortTitle = stringResource(R.string.card_generation_settings_reasoning_effort)
    val unsupportedSummary = stringResource(
        if (resolvedCustom == null) {
            R.string.card_generation_settings_reasoning_no_model
        } else {
            R.string.card_generation_settings_reasoning_unsupported
        },
    )
    val noteText = stringResource(R.string.card_generation_settings_note)

    ScaffoldPage(
        title = pageTitle,
        onBack = onBack,
        overlay = {
            GlassBottomSheet(
                show = showModelSheet,
                backdrop = currentGlassOverlayBackdrop(),
                progressiveBlur = false,
                title = modelTitle,
                onDismissRequest = { showModelSheet = false },
                insideMargin = DpSize(0.dp, 0.dp),
            ) { _ ->
                OptionalModelPickerContent(
                    pickerState = pickerState,
                    selectedSecondaryModelId = resolvedCustom?.model?.id,
                    followTitle = disabledTitle,
                    followSubtitle = disabledSubtitle,
                    onSelectModel = onSelectModel,
                )
            }
        },
    ) {
        item(key = "card_generation_settings_group") {
            SmallTitle(groupTitle)
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = modelTitle,
                    summary = modelSummary,
                    onClick = { showModelSheet = true },
                )
                if (effortOptions.size > 1) {
                    GlassDropdownPreference(
                        title = effortTitle,
                        items = effortLabels,
                        selectedIndex = selectedEffortIndex,
                        backdrop = currentGlassOverlayBackdrop(),
                        onSelectedIndexChange = onEffortChange,
                    )
                } else {
                    BasicComponent(
                        title = effortTitle,
                        summary = unsupportedSummary,
                        enabled = false,
                    )
                }
            }
            FooterHint(text = noteText)
        }
    }
}
