package com.example.model

enum class SubtitleFontSize(val labelResName: String, val sizeSp: Float, val lineBoxHeightDp: Int) {
    SMALL("small", 15f, 62),
    MEDIUM("medium", 17f, 70),
    LARGE("large", 20f, 82),
}

data class AppSettings(
    val apiKey: String = "",
    val subtitleEnabled: Boolean = true,
    val dubbingEnabled: Boolean = true,
    val overlayTransparent: Boolean = false,
    val subtitleFontSize: SubtitleFontSize = SubtitleFontSize.MEDIUM,
    val selectedVoiceId: String = VoiceCatalog.defaultVoice.id,
    val overlayX: Int = 0,
    val overlayY: Int = UNSET_OVERLAY_Y,
) {
    val hasApiKey: Boolean get() = apiKey.isNotBlank()
    val selectedVoice: DubbingVoice get() = VoiceCatalog.findById(selectedVoiceId)

    companion object {
        const val UNSET_OVERLAY_Y = Int.MIN_VALUE
    }
}

enum class ServiceStatus {
    IDLE,
    LISTENING,
    TRANSLATING,
    ERROR,
}

data class LiveSessionState(
    val isRunning: Boolean = false,
    val isDemoOverlayVisible: Boolean = false,
    val status: ServiceStatus = ServiceStatus.IDLE,
    val errorMessage: String? = null,
    val currentSubtitle: String = "",
    val recentLines: List<String> = emptyList(),
    val isDubbingSpeaking: Boolean = false,
)
