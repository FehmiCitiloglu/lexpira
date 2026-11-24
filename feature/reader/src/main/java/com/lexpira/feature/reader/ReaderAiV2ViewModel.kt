package com.lexpira.feature.reader

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.ai.api.AiImageAttachment
import com.lexpira.core.ai.domain.research.SocraticReadingMode
import com.lexpira.core.ai.domain.research.SocraticReadingService
import com.lexpira.core.ai.domain.research.SocraticStreamEvent
import com.lexpira.core.ai.domain.research.VisionAcademicResult
import com.lexpira.core.ai.domain.research.VisionAcademicService
import com.lexpira.core.ai.domain.research.VisionAcademicTask
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/**
 * Dedicated Hilt ViewModel for Phase 8 Reader AI 2.0 flows:
 * - BYOK Vision Academic Intelligence (`VisionConsentDialog` + LaTeX / Table / Figure analysis)
 * - Socratic Academic Reading Assistant (`document_metadata.domainHint`-aware streaming)
 *
 * Kept separate from [ReaderViewModel] so existing ReaderViewModel constructors/tests remain untouched.
 */
@HiltViewModel
class ReaderAiV2ViewModel @Inject constructor(
    private val visionService: VisionAcademicService,
    private val socraticService: SocraticReadingService,
    private val database: LexpiraDatabase,
    private val preferencesStore: UserPreferenceSource,
) : ViewModel() {

    sealed interface VisionUiState {
        data object Hidden : VisionUiState
        data class ConsentPreview(
            val previewBitmap: Bitmap,
            val attachment: AiImageAttachment,
            val pageIndex: Int,
            val selectedTask: VisionAcademicTask = VisionAcademicTask.EQUATION_TO_LATEX,
            val userHint: String = "",
        ) : VisionUiState
        data class Loading(val task: VisionAcademicTask, val pageIndex: Int) : VisionUiState
        data class Ready(val result: VisionAcademicResult, val pageIndex: Int) : VisionUiState
        data class Error(val message: String, val pageIndex: Int) : VisionUiState
    }

    data class SocraticUiState(
        val visible: Boolean = false,
        val documentId: String? = null,
        val documentTitle: String = "",
        val pageIndex: Int = 0,
        val passageText: String = "",
        val domainHint: String? = null,
        val mode: SocraticReadingMode = SocraticReadingMode.SOCRATIC_QUESTIONS,
        val requiresConsent: Boolean = false,
        val isStreaming: Boolean = false,
        val streamedText: String = "",
        val providerLabel: String? = null,
        val latencyMillis: Long? = null,
        val error: String? = null,
    )

    private val _visionState = MutableStateFlow<VisionUiState>(VisionUiState.Hidden)
    val visionState: StateFlow<VisionUiState> = _visionState.asStateFlow()

    private val _socraticState = MutableStateFlow(SocraticUiState())
    val socraticState: StateFlow<SocraticUiState> = _socraticState.asStateFlow()

    private var visionJob: Job? = null
    private var socraticJob: Job? = null

    // ---- BYOK Vision ---------------------------------------------------------

    fun openVisionConsentForBitmap(bitmap: Bitmap, pageIndex: Int) {
        viewModelScope.launch(Dispatchers.Default) {
            val encoded = encodeWithinLimit(bitmap)
            if (encoded == null) {
                _visionState.value = VisionUiState.Error(
                    message = "Cropped image could not be compressed under 1 MiB.",
                    pageIndex = pageIndex,
                )
                return@launch
            }
            _visionState.value = VisionUiState.ConsentPreview(
                previewBitmap = bitmap,
                attachment = encoded,
                pageIndex = pageIndex,
            )
        }
    }

    fun updateVisionTask(task: VisionAcademicTask) {
        val current = _visionState.value as? VisionUiState.ConsentPreview ?: return
        _visionState.value = current.copy(selectedTask = task)
    }

    fun updateVisionHint(hint: String) {
        val current = _visionState.value as? VisionUiState.ConsentPreview ?: return
        _visionState.value = current.copy(userHint = hint)
    }

    fun confirmAndRunVision() {
        val preview = _visionState.value as? VisionUiState.ConsentPreview ?: return
        visionJob?.cancel()
        visionJob = viewModelScope.launch {
            _visionState.value = VisionUiState.Loading(preview.selectedTask, preview.pageIndex)
            when (
                val res = visionService.analyzeCrop(
                    task = preview.selectedTask,
                    image = preview.attachment,
                    userHint = preview.userHint.takeIf { it.isNotBlank() },
                    explicitConsent = true,
                )
            ) {
                is AppResult.Ok -> _visionState.value = VisionUiState.Ready(res.value, preview.pageIndex)
                is AppResult.Err -> _visionState.value = VisionUiState.Error(res.error.toString(), preview.pageIndex)
            }
        }
    }

    fun dismissVision() {
        visionJob?.cancel()
        _visionState.value = VisionUiState.Hidden
    }

    // ---- Socratic Reading Assistant ------------------------------------------

    fun openSocraticReading(
        documentId: String?,
        documentTitle: String,
        pageIndex: Int,
        passageText: String,
        initialMode: SocraticReadingMode = SocraticReadingMode.SOCRATIC_QUESTIONS,
    ) {
        socraticJob?.cancel()
        viewModelScope.launch {
            val domainHint = withContext(Dispatchers.IO) {
                documentId?.let { database.documentMetadataDao().getByDocumentId(it)?.domainHint?.trim()?.takeIf { h -> h.isNotEmpty() } }
            }
            val prefs = preferencesStore.preferences.first().ai
            _socraticState.value = SocraticUiState(
                visible = true,
                documentId = documentId,
                documentTitle = documentTitle,
                pageIndex = pageIndex,
                passageText = passageText,
                domainHint = domainHint,
                mode = initialMode,
                requiresConsent = !prefs.rememberConsent,
            )
            if (prefs.rememberConsent) {
                runSocraticStream(explicitConsent = true)
            }
        }
    }

    fun selectSocraticMode(mode: SocraticReadingMode) {
        _socraticState.update { it.copy(mode = mode, error = null) }
        if (!_socraticState.value.requiresConsent) {
            runSocraticStream(explicitConsent = true)
        }
    }

    fun confirmAndRunSocratic() {
        _socraticState.update { it.copy(requiresConsent = false, error = null) }
        runSocraticStream(explicitConsent = true)
    }

    fun cancelSocraticStream() {
        socraticJob?.cancel()
        _socraticState.update { it.copy(isStreaming = false) }
    }

    fun dismissSocratic() {
        socraticJob?.cancel()
        _socraticState.value = SocraticUiState(visible = false)
    }

    private fun runSocraticStream(explicitConsent: Boolean) {
        socraticJob?.cancel()
        val state = _socraticState.value
        _socraticState.update {
            it.copy(
                isStreaming = true,
                streamedText = "",
                error = null,
                providerLabel = null,
                latencyMillis = null,
            )
        }
        socraticJob = viewModelScope.launch {
            socraticService.streamAnalysis(
                documentId = state.documentId,
                documentTitle = state.documentTitle,
                pageIndex = state.pageIndex,
                passageText = state.passageText,
                mode = state.mode,
                explicitConsent = explicitConsent,
            ).collect { ev ->
                when (ev) {
                    is SocraticStreamEvent.Delta -> {
                        _socraticState.update { s -> s.copy(streamedText = s.streamedText + ev.text) }
                    }
                    is SocraticStreamEvent.Completed -> {
                        _socraticState.update { s ->
                            s.copy(
                                isStreaming = false,
                                streamedText = ev.text,
                                domainHint = ev.domainHint ?: s.domainHint,
                                providerLabel = "${ev.providerId}/${ev.modelId}",
                                latencyMillis = ev.latencyMillis,
                            )
                        }
                    }
                    is SocraticStreamEvent.Failed -> {
                        _socraticState.update { s ->
                            s.copy(isStreaming = false, error = ev.error.toString())
                        }
                    }
                }
            }
        }
    }

    companion object {
        /**
         * Encodes [bitmap] strictly within [AiImageAttachment.MAX_BYTES] (1 MiB):
         * prefers lossless PNG for crisp equations/tables when small enough, then progressively
         * compresses as JPEG downscaling if needed.
         */
        fun encodeWithinLimit(bitmap: Bitmap): AiImageAttachment? {
            if (bitmap.isRecycled) return null
            val pngBytes = ByteArrayOutputStream().use { baos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
                baos.toByteArray()
            }
            if (pngBytes.size <= AiImageAttachment.MAX_BYTES) {
                return AiImageAttachment(
                    mimeType = "image/png",
                    bytes = pngBytes,
                    widthPx = bitmap.width,
                    heightPx = bitmap.height,
                )
            }
            for (quality in listOf(90, 80, 68, 55)) {
                val jpg = ByteArrayOutputStream().use { baos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                    baos.toByteArray()
                }
                if (jpg.size <= AiImageAttachment.MAX_BYTES) {
                    return AiImageAttachment(
                        mimeType = "image/jpeg",
                        bytes = jpg,
                        widthPx = bitmap.width,
                        heightPx = bitmap.height,
                    )
                }
            }
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width / 2).coerceAtLeast(1),
                (bitmap.height / 2).coerceAtLeast(1),
                true,
            )
            return try {
                val jpg = ByteArrayOutputStream().use { baos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                    baos.toByteArray()
                }
                if (jpg.size <= AiImageAttachment.MAX_BYTES) {
                    AiImageAttachment("image/jpeg", jpg, scaled.width, scaled.height)
                } else {
                    null
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }
    }
}
