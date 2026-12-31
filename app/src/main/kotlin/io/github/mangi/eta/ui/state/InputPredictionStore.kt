package io.github.mangi.eta.ui.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 输入预测的会话级占位文本。回复结束后由 AgentAppState 写入，
 * 输入框在空输入时读取显示；用户填充或发送新消息后清除。
 * 只存内存，不落盘。
 */
internal object InputPredictionStore {
    private val _predictions = MutableStateFlow<Map<String, String>>(emptyMap())
    val predictions: StateFlow<Map<String, String>> = _predictions.asStateFlow()

    fun set(conversationId: String, prediction: String?) {
        _predictions.update { current ->
            if (prediction.isNullOrBlank()) current - conversationId
            else current + (conversationId to prediction)
        }
    }

    fun clear(conversationId: String?) {
        if (conversationId == null) return
        _predictions.update { it - conversationId }
    }
}
