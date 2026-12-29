package com.dreamlanding.android.data

/**
 * Hidden Chat & Voice interface contract reserved for future voice-call / voice-message integration.
 *
 * UI is intentionally disabled (`FEATURE_CHAT_UI_ENABLED = false`) per user preference:
 * - No tab, no drawer item, no settings entry card.
 * - Data layer & repository contract stay ready so voice playback/recording can be plugged in cleanly later.
 */
object ChatVoiceFeatureFlags {
    const val FEATURE_CHAT_UI_ENABLED: Boolean = false
    const val FEATURE_VOICE_PLAYBACK_READY: Boolean = false
    const val FEATURE_VOICE_RECORDING_READY: Boolean = false
}

enum class ChatMessageKind {
    TEXT,
    IMAGE,
    VOICE,
    SYSTEM
}

data class ChatVoiceMessage(
    val seq: Long,
    val charId: String,
    val role: String, // "user" | "assistant" | "system"
    val kind: ChatMessageKind = ChatMessageKind.TEXT,
    val text: String = "",
    val mediaUrl: String? = null,
    val voiceDurationSec: Float? = null,
    val createdAt: String = ""
)

data class ChatVoiceDigest(
    val charId: String,
    val displayName: String,
    val lastSeq: Long,
    val unreadCount: Int,
    val lastKind: ChatMessageKind = ChatMessageKind.TEXT,
    val updatedAt: String = ""
)

interface ChatVoiceRepository {
    suspend fun fetchDigests(): List<ChatVoiceDigest>
    suspend fun fetchHistory(charId: String, limit: Int = 30, beforeSeq: Long? = null): List<ChatVoiceMessage>
    suspend fun sendText(charId: String, text: String): ChatVoiceMessage
    suspend fun sendVoice(charId: String, audioFilePath: String, durationSec: Float): ChatVoiceMessage
    fun markRead(charId: String, upToSeq: Long)
}

/**
 * Default dormant implementation until voice endpoints are enabled.
 */
class DormantChatVoiceRepository : ChatVoiceRepository {
    override suspend fun fetchDigests(): List<ChatVoiceDigest> = emptyList()
    override suspend fun fetchHistory(charId: String, limit: Int, beforeSeq: Long?): List<ChatVoiceMessage> = emptyList()
    override suspend fun sendText(charId: String, text: String): ChatVoiceMessage {
        throw UnsupportedOperationException("Chat/Voice UI is currently disabled")
    }
    override suspend fun sendVoice(charId: String, audioFilePath: String, durationSec: Float): ChatVoiceMessage {
        throw UnsupportedOperationException("Voice recording is not enabled yet")
    }
    override fun markRead(charId: String, upToSeq: Long) = Unit
}
