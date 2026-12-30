package com.oam.zenithmovies.watchtogether

import com.google.gson.Gson
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure Kotlin room-code parser, salted topic hashing, share-text formatting,
 * wire JSON serialization, and playback drift-prediction math for Watch Together.
 */
object WatchTogetherRoomCodec {

    // Unambiguous uppercase alphanumeric characters (excludes 0, O, 1, I, L)
    private const val CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    private const val TOPIC_SALT = "zenithmovies:watch_together:v1:"
    private val random = SecureRandom()
    private val gson = Gson()

    private val DEEP_LINK_REGEX = Regex(
        """zenithmovies://watch/([A-Za-z0-9\-_]{5,12})""",
        RegexOption.IGNORE_CASE
    )
    private val PREFIXED_CODE_REGEX = Regex(
        """\b([EHNehn][2-9A-HJ-KM-NP-Za-hj-km-z]{2}[\s\-]?[2-9A-HJ-KM-NP-Za-hj-km-z]{3})\b"""
    )

    data class ParsedRoomCode(
        val normalizedCode: String,
        val displayCode: String,
        val relay: WatchTogetherRelay
    )

    fun generateRoomCode(relay: WatchTogetherRelay): ParsedRoomCode {
        val sb = StringBuilder(6).append(relay.codePrefix)
        repeat(5) {
            sb.append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)])
        }
        val code = sb.toString()
        return ParsedRoomCode(
            normalizedCode = code,
            displayCode = formatDisplayCode(code),
            relay = relay
        )
    }

    /**
     * Parses a user-entered room code, pasted WhatsApp invite text, or `zenithmovies://watch/...` URI.
     * Returns null if the input does not match a valid 6-char room code with a supported relay prefix.
     */
    fun parseRoomInput(raw: String?): ParsedRoomCode? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()

        // 1. Check deep link inside pasted invite text first
        val deepMatch = DEEP_LINK_REGEX.find(trimmed)
        if (deepMatch != null) {
            parseNormalizedSixChar(deepMatch.groupValues[1])?.let { return it }
        }

        // 2. Check for an explicit 6-char code embedded in a share message
        if (trimmed.length > 10) {
            val inlineMatch = PREFIXED_CODE_REGEX.find(trimmed)
            if (inlineMatch != null) {
                parseNormalizedSixChar(inlineMatch.groupValues[1])?.let { return it }
            }
        }

        // 3. Direct manual entry (strip hyphens/spaces)
        return parseNormalizedSixChar(trimmed)
    }

    private fun parseNormalizedSixChar(candidate: String): ParsedRoomCode? {
        val clean = candidate
            .uppercase()
            .replace("-", "")
            .replace(" ", "")
            .trim()
        if (clean.length != 6) return null
        val relay = WatchTogetherRelay.fromCodePrefix(clean.first()) ?: return null
        if (!clean.drop(1).all { it in '2'..'9' || it in 'A'..'Z' }) return null
        return ParsedRoomCode(
            normalizedCode = clean,
            displayCode = formatDisplayCode(clean),
            relay = relay
        )
    }

    fun formatDisplayCode(normalizedCode: String): String {
        val clean = normalizedCode.uppercase().replace("-", "").trim()
        return if (clean.length == 6) "${clean.substring(0, 3)}-${clean.substring(3)}" else clean
    }

    /**
     * Maps a short 6-character code to a salted 24-hex-char topic ID so public relay topics
     * cannot be stumbled into by casual topic browsers.
     */
    fun roomTopicToken(normalizedCode: String): String {
        val clean = normalizedCode.uppercase().replace("-", "").trim()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((TOPIC_SALT + clean).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun mqttRootTopic(normalizedCode: String): String =
        "zenithmovies/wt/v1/${roomTopicToken(normalizedCode)}"

    fun mqttStateTopic(normalizedCode: String): String =
        "${mqttRootTopic(normalizedCode)}/state"

    fun mqttEventsTopic(normalizedCode: String): String =
        "${mqttRootTopic(normalizedCode)}/events"

    fun ntfyTopic(normalizedCode: String): String =
        "zm-wt-v1-${roomTopicToken(normalizedCode)}"

    fun buildDeepLink(normalizedCode: String): String =
        "zenithmovies://watch/${normalizedCode.uppercase().replace("-", "")}"

    fun buildShareInviteText(
        roomCode: String,
        title: String,
        season: Int? = null,
        episode: Int? = null
    ): String {
        val display = formatDisplayCode(roomCode)
        val epSuffix = if (season != null && episode != null && season > 0 && episode > 0) {
            " (S$season:E$episode)"
        } else {
            ""
        }
        return buildString {
            appendLine("Watch $title$epSuffix with me on Zenith Movies!")
            appendLine("Room Code: $display")
            appendLine()
            appendLine("Open Zenith Movies -> Tap Watch Together (Friends icon) -> Enter $display")
            append("Direct Link: ${buildDeepLink(roomCode)}")
        }
    }

    fun encodeWireMessage(message: WatchTogetherWireMessage): String = gson.toJson(message)

    fun decodeWireMessage(json: String?): WatchTogetherWireMessage? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            gson.fromJson(json, WatchTogetherWireMessage::class.java)
        }.getOrNull()?.takeIf { it.kind.isNotBlank() }
    }

    /**
     * Computes where the synchronized video should be right now given the last received command,
     * local monotonic elapsed time since receipt, playback state, and speed.
     * Uses local monotonic delta rather than cross-device wall clocks to avoid phone clock skew.
     */
    fun predictTargetPositionMs(
        basePositionMs: Long,
        isPlaying: Boolean,
        playbackSpeed: Float,
        elapsedSinceReceivedMs: Long,
        networkTransitAllowanceMs: Long = 0L
    ): Long {
        val safeBase = basePositionMs.coerceAtLeast(0L)
        if (!isPlaying) return safeBase
        val safeSpeed = playbackSpeed.coerceIn(0.25f, 3.0f)
        val forwardDelta = ((elapsedSinceReceivedMs.coerceIn(0L, 120_000L) + networkTransitAllowanceMs.coerceIn(0L, 1_500L)) * safeSpeed)
            .roundToLong()
        return (safeBase + forwardDelta).coerceAtLeast(0L)
    }

    /**
     * Returns true only when local playback has drifted noticeably from the room state,
     * avoiding micro-stutters while keeping paused frames and active playback tightly aligned.
     */
    fun shouldCorrectDrift(
        localPositionMs: Long,
        targetPositionMs: Long,
        isPlaying: Boolean,
        playingToleranceMs: Long = 1_650L,
        pausedToleranceMs: Long = 550L
    ): Boolean {
        val threshold = if (isPlaying) playingToleranceMs else pausedToleranceMs
        return abs(localPositionMs - targetPositionMs) >= threshold
    }
}
