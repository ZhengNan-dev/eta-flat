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
import io.github.mangi.eta.data.model.ConversationTitleSettings
import io.github.mangi.eta.data.model.InputPredictionSettings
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
import top.yukonga.miuix.kmp.preference.SwitchPreference

private enum class IndependentModelTarget { CARD, TITLE, PREDICTION }

/**
 * 独立模型设置页：卡片生成、自动对话标题、输入预测三个单独模型合并在一页，
 * 各自的开关 / 模型选择 / 思考强度互不影响，配置存储沿用原有三份设置。
 */
@Composable
internal fun IndependentModelsSettingsScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val primaryProviderId by RuntimeConfigRepository.selectedProviderIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val primaryModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val cardSettings by RuntimeConfigRepository.cardGenerationSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = CardGenerationSettings())
    val titleSettings by RuntimeConfigRepository.conversationTitleSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = ConversationTitleSettings())
    val predictionSettings by RuntimeConfigRepository.inputPredictionSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = InputPredictionSettings())

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    val pickerState = remember(providers, primaryProviderId, primaryModelId) {
        AgentModelPickerProjector.project(providers, primaryProviderId, primaryModelId)
    }
    val primaryModelName = pickerState.selectedModel?.displayName

    var sheetTarget by remember { mutableStateOf<IndependentModelTarget?>(null) }

    // ---- 卡片生成 ----
    val cardResolved = remember(providers, cardSettings.modelId) {
        cardSettings.modelId?.takeIf { it.isNotBlank() }?.let { providers.enabledModel(it) }
    }
    val cardDisabledTitle = stringResource(R.string.card_generation_settings_disabled)
    val cardModelSummary = cardResolved?.let { (provider, model) ->
        "${provider.name} / ${model.displayName}"
    } ?: cardDisabledTitle
    val cardCapabilities = remember(providers, cardResolved) {
        cardResolved?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val cardEffortOptions = remember(cardCapabilities) {
        listOf<ReasoningEffort?>(null) + cardCapabilities?.selectableEfforts.orEmpty()
    }
    val cardAutoLabel = stringResource(R.string.card_generation_settings_reasoning_auto_minimal)
    val cardDefaultLabel = stringResource(R.string.card_generation_settings_reasoning_provider_default)
    val cardEffortLabels = cardEffortOptions.map { effort ->
        when (effort) {
            null -> cardAutoLabel
            ReasoningEffort.DEFAULT -> cardDefaultLabel
            else -> effort.displayName
        }
    }
    val cardEffortIndex = cardEffortOptions.indexOf(cardSettings.resolvedReasoningEffort)
        .takeIf { it >= 0 } ?: 0

    // ---- 自动标题 ----
    val titleResolved = remember(providers, titleSettings.modelId) {
        titleSettings.modelId?.takeIf { it.isNotBlank() }?.let { providers.enabledModel(it) }
    }
    val titleFollowTitle = stringResource(R.string.conversation_title_settings_follow_conversation)
    val titleModelSummary = when {
        titleResolved != null -> "${titleResolved.provider.name} / ${titleResolved.model.displayName}"
        !primaryModelName.isNullOrBlank() ->
            stringResource(R.string.conversation_title_settings_follow_conversation_with_name, primaryModelName)
        else -> titleFollowTitle
    }
    val titleCapabilities = remember(providers, titleResolved, primaryModelId) {
        (titleResolved ?: providers.enabledModel(primaryModelId))?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val titleEffortOptions = remember(titleCapabilities) {
        listOf<ReasoningEffort?>(null) + titleCapabilities?.selectableEfforts.orEmpty()
    }
    val titleAutoLabel = stringResource(R.string.conversation_title_settings_reasoning_auto_minimal)
    val titleDefaultLabel = stringResource(R.string.conversation_title_settings_reasoning_provider_default)
    val titleEffortLabels = titleEffortOptions.map { effort ->
        when (effort) {
            null -> titleAutoLabel
            ReasoningEffort.DEFAULT -> titleDefaultLabel
            else -> effort.displayName
        }
    }
    val titleEffortIndex = titleEffortOptions.indexOf(titleSettings.resolvedReasoningEffort)
        .takeIf { it >= 0 } ?: 0

    // ---- 输入预测 ----
    val predictionResolved = remember(providers, predictionSettings.modelId) {
        predictionSettings.modelId?.takeIf { it.isNotBlank() }?.let { providers.enabledModel(it) }
    }
    val predictionFollowTitle = stringResource(R.string.input_prediction_settings_follow_conversation)
    val predictionModelSummary = when {
        predictionResolved != null ->
            "${predictionResolved.provider.name} / ${predictionResolved.model.displayName}"
        !primaryModelName.isNullOrBlank() ->
            stringResource(R.string.input_prediction_settings_follow_conversation_with_name, primaryModelName)
        else -> predictionFollowTitle
    }
    // 固定五档：跟随当前会话 / 模型默认 / Low / High / Max，超出模型支持范围时运行时归一化。
    val predictionEffortValues = listOf(
        InputPredictionSettings.EFFORT_FOLLOW,
        ReasoningEffort.DEFAULT.wireValue,
        ReasoningEffort.LOW.wireValue,
        ReasoningEffort.HIGH.wireValue,
        ReasoningEffort.MAX.wireValue,
    )
    val predictionEffortLabels = listOf(
        stringResource(R.string.input_prediction_settings_reasoning_follow),
        stringResource(R.string.input_prediction_settings_reasoning_provider_default),
        ReasoningEffort.LOW.displayName,
        ReasoningEffort.HIGH.displayName,
        ReasoningEffort.MAX.displayName,
    )
    val predictionEffortIndex = predictionEffortValues.indexOf(predictionSettings.reasoningEffort)
        .takeIf { it >= 0 } ?: predictionEffortValues.indexOf(ReasoningEffort.LOW.wireValue)

    fun keepEffortOrNull(
        current: ReasoningEffort?,
        modelId: String?,
        fallbackToPrimary: Boolean,
    ): String? {
        val target = modelId?.let { providers.enabledModel(it) }
            ?: if (fallbackToPrimary) providers.enabledModel(primaryModelId) else null
        val capabilities = target?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        val keep = current != null && capabilities?.selectableEfforts?.contains(current) == true
        return if (keep) current.wireValue else null
    }

    val onSelectModel: (String?) -> Unit = { modelId ->
        val target = sheetTarget
        sheetTarget = null
        scope.launch {
            when (target) {
                IndependentModelTarget.CARD -> {
                    val clean = modelId?.takeIf { it.isNotBlank() }
                    RuntimeConfigRepository.setCardGenerationSettings(
                        cardSettings.copy(
                            modelId = clean,
                            reasoningEffort = keepEffortOrNull(
                                cardSettings.resolvedReasoningEffort, clean, fallbackToPrimary = false,
                            ),
                        ),
                    )
                }
                IndependentModelTarget.TITLE -> RuntimeConfigRepository.setConversationTitleSettings(
                    titleSettings.copy(
                        modelId = modelId,
                        reasoningEffort = keepEffortOrNull(
                            titleSettings.resolvedReasoningEffort, modelId, fallbackToPrimary = true,
                        ),
                    ),
                )
                IndependentModelTarget.PREDICTION ->
                    RuntimeConfigRepository.setInputPredictionSettings(
                        predictionSettings.copy(modelId = modelId),
                    )
                null -> Unit
            }
        }
    }

    val sheetTitle = when (sheetTarget) {
        IndependentModelTarget.CARD -> stringResource(R.string.card_generation_settings_model)
        IndependentModelTarget.TITLE -> stringResource(R.string.conversation_title_settings_model)
        IndependentModelTarget.PREDICTION -> stringResource(R.string.input_prediction_settings_model)
        null -> ""
    }
    val sheetFollowTitle = when (sheetTarget) {
        IndependentModelTarget.CARD -> cardDisabledTitle
        IndependentModelTarget.TITLE -> titleFollowTitle
        IndependentModelTarget.PREDICTION -> predictionFollowTitle
        null -> ""
    }
    val sheetFollowSubtitle = when (sheetTarget) {
        IndependentModelTarget.CARD ->
            stringResource(R.string.card_generation_settings_disabled_hint)
        IndependentModelTarget.TITLE -> primaryModelName?.let {
            stringResource(R.string.conversation_title_settings_follow_conversation_with_name, it)
        } ?: stringResource(R.string.conversation_title_settings_follow_conversation_hint)
        IndependentModelTarget.PREDICTION -> primaryModelName?.let {
            stringResource(R.string.input_prediction_settings_follow_conversation_with_name, it)
        } ?: stringResource(R.string.input_prediction_settings_follow_conversation_hint)
        null -> ""
    }
    val sheetSelectedModelId = when (sheetTarget) {
        IndependentModelTarget.CARD -> cardResolved?.model?.id
        IndependentModelTarget.TITLE -> titleResolved?.model?.id
        IndependentModelTarget.PREDICTION -> predictionResolved?.model?.id
        null -> null
    }

    ScaffoldPage(
        title = stringResource(R.string.independent_models_settings_title),
        onBack = onBack,
        overlay = {
            GlassBottomSheet(
                show = sheetTarget != null,
                backdrop = currentGlassOverlayBackdrop(),
                progressiveBlur = false,
                title = sheetTitle,
                onDismissRequest = { sheetTarget = null },
                insideMargin = DpSize(0.dp, 0.dp),
            ) { _ ->
                OptionalModelPickerContent(
                    pickerState = pickerState,
                    selectedSecondaryModelId = sheetSelectedModelId,
                    followTitle = sheetFollowTitle,
                    followSubtitle = sheetFollowSubtitle,
                    onSelectModel = onSelectModel,
                )
            }
        },
    ) {
        item(key = "independent_card_group") {
            SmallTitle(stringResource(R.string.card_generation_settings_title))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.card_generation_settings_model),
                    summary = cardModelSummary,
                    onClick = { sheetTarget = IndependentModelTarget.CARD },
                )
                if (cardEffortOptions.size > 1) {
                    GlassDropdownPreference(
                        title = stringResource(R.string.card_generation_settings_reasoning_effort),
                        items = cardEffortLabels,
                        selectedIndex = cardEffortIndex,
                        backdrop = currentGlassOverlayBackdrop(),
                        onSelectedIndexChange = { index ->
                            val chosen = cardEffortOptions.getOrNull(index)
                            scope.launch {
                                RuntimeConfigRepository.setCardGenerationSettings(
                                    cardSettings.copy(reasoningEffort = chosen?.wireValue),
                                )
                            }
                        },
                    )
                } else {
                    BasicComponent(
                        title = stringResource(R.string.card_generation_settings_reasoning_effort),
                        summary = stringResource(
                            if (cardResolved == null) {
                                R.string.card_generation_settings_reasoning_no_model
                            } else {
                                R.string.card_generation_settings_reasoning_unsupported
                            },
                        ),
                        enabled = false,
                    )
                }
            }
            FooterHint(text = stringResource(R.string.card_generation_settings_note))
        }
        item(key = "independent_title_group") {
            SmallTitle(stringResource(R.string.conversation_title_settings_title))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.conversation_title_settings_enabled),
                    checked = titleSettings.enabled,
                    onCheckedChange = { checked ->
                        scope.launch {
                            RuntimeConfigRepository.setConversationTitleSettings(
                                titleSettings.copy(enabled = checked),
                            )
                        }
                    },
                )
                ArrowPreference(
                    title = stringResource(R.string.conversation_title_settings_model),
                    summary = titleModelSummary,
                    enabled = titleSettings.enabled,
                    onClick = { sheetTarget = IndependentModelTarget.TITLE },
                )
                if (titleEffortOptions.size > 1) {
                    GlassDropdownPreference(
                        title = stringResource(R.string.conversation_title_settings_reasoning_effort),
                        items = titleEffortLabels,
                        selectedIndex = titleEffortIndex,
                        backdrop = currentGlassOverlayBackdrop(),
                        enabled = titleSettings.enabled,
                        onSelectedIndexChange = { index ->
                            val chosen = titleEffortOptions.getOrNull(index)
                            scope.launch {
                                RuntimeConfigRepository.setConversationTitleSettings(
                                    titleSettings.copy(reasoningEffort = chosen?.wireValue),
                                )
                            }
                        },
                    )
                } else {
                    BasicComponent(
                        title = stringResource(R.string.conversation_title_settings_reasoning_effort),
                        summary = stringResource(
                            R.string.conversation_title_settings_reasoning_unsupported,
                        ),
                        enabled = false,
                    )
                }
            }
            FooterHint(text = stringResource(R.string.conversation_title_settings_note))
        }
        item(key = "independent_prediction_group") {
            SmallTitle(stringResource(R.string.input_prediction_settings_title))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.input_prediction_settings_enabled),
                    checked = predictionSettings.enabled,
                    onCheckedChange = { checked ->
                        scope.launch {
                            RuntimeConfigRepository.setInputPredictionSettings(
                                predictionSettings.copy(enabled = checked),
                            )
                        }
                    },
                )
                ArrowPreference(
                    title = stringResource(R.string.input_prediction_settings_model),
                    summary = predictionModelSummary,
                    enabled = predictionSettings.enabled,
                    onClick = { sheetTarget = IndependentModelTarget.PREDICTION },
                )
                GlassDropdownPreference(
                    title = stringResource(R.string.input_prediction_settings_reasoning_effort),
                    items = predictionEffortLabels,
                    selectedIndex = predictionEffortIndex,
                    backdrop = currentGlassOverlayBackdrop(),
                    enabled = predictionSettings.enabled,
                    onSelectedIndexChange = { index ->
                        val chosen = predictionEffortValues.getOrNull(index)
                        if (chosen != null) {
                            scope.launch {
                                RuntimeConfigRepository.setInputPredictionSettings(
                                    predictionSettings.copy(reasoningEffort = chosen),
                                )
                            }
                        }
                    },
                )
            }
            FooterHint(text = stringResource(R.string.input_prediction_settings_note))
        }
    }
}
