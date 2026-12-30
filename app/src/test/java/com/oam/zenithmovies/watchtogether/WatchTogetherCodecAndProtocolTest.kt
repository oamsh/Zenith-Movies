package com.oam.zenithmovies.watchtogether

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchTogetherCodecAndProtocolTest {

    @Test
    fun `room code generation embeds relay prefix and parses cleanly`() {
        WatchTogetherRelay.entries.forEach { relay ->
            val generated = WatchTogetherRoomCodec.generateRoomCode(relay)
            assertEquals(6, generated.normalizedCode.length)
            assertEquals(relay.codePrefix, generated.normalizedCode.first())
            assertEquals(7, generated.displayCode.length)
            assertEquals('-', generated.displayCode[3])

            val reparsed = WatchTogetherRoomCodec.parseRoomInput(generated.displayCode.lowercase())
            assertNotNull(reparsed)
            assertEquals(generated.normalizedCode, reparsed?.normalizedCode)
            assertEquals(relay, reparsed?.relay)
        }
    }

    @Test
    fun `room input parser extracts codes from share invite text and deep links`() {
        val shareText = WatchTogetherRoomCodec.buildShareInviteText(
            roomCode = "E7K49M",
            title = "Inception"
        )
        val parsedFromShare = WatchTogetherRoomCodec.parseRoomInput(shareText)
        assertNotNull(parsedFromShare)
        assertEquals("E7K49M", parsedFromShare?.normalizedCode)
        assertEquals(WatchTogetherRelay.EMQX, parsedFromShare?.relay)

        val parsedFromDeepLink = WatchTogetherRoomCodec.parseRoomInput("zenithmovies://watch/N8P-32W")
        assertNotNull(parsedFromDeepLink)
        assertEquals("N8P32W", parsedFromDeepLink?.normalizedCode)
        assertEquals(WatchTogetherRelay.NTFY, parsedFromDeepLink?.relay)

        assertNull(WatchTogetherRoomCodec.parseRoomInput("INVALID"))
        assertNull(WatchTogetherRoomCodec.parseRoomInput("X7K49M")) // unsupported prefix X
    }

    @Test
    fun `salted topic token is deterministic and fixed length`() {
        val t1 = WatchTogetherRoomCodec.roomTopicToken("E7K-49M")
        val t2 = WatchTogetherRoomCodec.roomTopicToken("e7k49m")
        val t3 = WatchTogetherRoomCodec.roomTopicToken("E7K49N")
        assertEquals(24, t1.length)
        assertEquals(t1, t2)
        assertNotEquals(t1, t3)
    }

    @Test
    fun `wire message JSON roundtrip preserves playback and media metadata`() {
        val msg = WatchTogetherWireMessage(
            kind = "state",
            seq = 14L,
            actionId = "act123",
            senderId = "peerA",
            senderName = "Oam",
            hostId = "peerA",
            hostOnly = true,
            isPlaying = true,
            posMs = 1_450_000L,
            speed = 1.25f,
            sentWallMs = 1700000000000L,
            media = WatchTogetherMediaPayload(
                tmdbId = 27205,
                title = "Inception",
                cleanTitle = "Inception",
                isTv = false,
                posterUrl = "https://image.tmdb.org/t/p/w500/test.jpg"
            )
        )
        val json = WatchTogetherRoomCodec.encodeWireMessage(msg)
        val decoded = WatchTogetherRoomCodec.decodeWireMessage(json)
        assertNotNull(decoded)
        assertEquals("state", decoded?.kind)
        assertEquals(14L, decoded?.seq)
        assertEquals(true, decoded?.hostOnly)
        assertEquals(1_450_000L, decoded?.posMs)
        assertEquals(27205, decoded?.media?.tmdbId)
        assertEquals("Inception", decoded?.media?.cleanTitle)
    }

    @Test
    fun `drift prediction and correction thresholds behave safely`() {
        val pausedPos = WatchTogetherRoomCodec.predictTargetPositionMs(
            basePositionMs = 60_000L,
            isPlaying = false,
            playbackSpeed = 1.5f,
            elapsedSinceReceivedMs = 4_000L
        )
        assertEquals(60_000L, pausedPos)

        val playingPos = WatchTogetherRoomCodec.predictTargetPositionMs(
            basePositionMs = 60_000L,
            isPlaying = true,
            playbackSpeed = 1.5f,
            elapsedSinceReceivedMs = 2_000L
        )
        assertEquals(63_000L, playingPos)

        // Small jitter while playing (< 1.65s) should NOT cause jarring seeks
        assertFalse(
            WatchTogetherRoomCodec.shouldCorrectDrift(
                localPositionMs = 61_000L,
                targetPositionMs = 61_900L,
                isPlaying = true
            )
        )
        // Larger drift (>= 1.65s) triggers sync correction
        assertTrue(
            WatchTogetherRoomCodec.shouldCorrectDrift(
                localPositionMs = 60_000L,
                targetPositionMs = 62_100L,
                isPlaying = true
            )
        )
        // Paused frame uses tighter threshold
        assertTrue(
            WatchTogetherRoomCodec.shouldCorrectDrift(
                localPositionMs = 60_000L,
                targetPositionMs = 60_800L,
                isPlaying = false
            )
        )
    }

    @Test
    fun `mqtt packet codec handles connect subscribe fragmented publish and connack cleanly`() {
        val connectBytes = MqttWebSocketPacketCodec.encodeConnect("zm_test_1", keepAliveSec = 25)
        assertEquals(0x10, connectBytes[0].toInt() and 0xFF)

        val subBytes = MqttWebSocketPacketCodec.encodeSubscribe(7, "zenithmovies/wt/v1/abc/#", qos = 1)
        assertEquals(0x82, subBytes[0].toInt() and 0xFF)

        val connAck = byteArrayOf(0x20, 0x02, 0x00, 0x00)
        val subAck = byteArrayOf(0x90.toByte(), 0x03, 0x00, 0x07, 0x01)
        val pubPayload = """{"v":1,"kind":"play","posMs":12000}""".toByteArray(Charsets.UTF_8)
        val pub = MqttWebSocketPacketCodec.encodePublish(
            topic = "zenithmovies/wt/v1/abc/events",
            payload = pubPayload,
            qos = 1,
            retain = true,
            packetId = 42
        )

        // Feed fragmented WebSocket frames (split inside publish packet)
        val combined = connAck + subAck + pub
        val splitPoint = combined.size - 5
        val chunk1 = combined.copyOfRange(0, splitPoint)
        val chunk2 = combined.copyOfRange(splitPoint, combined.size)

        val (firstPackets, leftover1) = MqttWebSocketPacketCodec.decodeIncomingPackets(chunk1)
        assertEquals(2, firstPackets.size)
        assertTrue(firstPackets[0] is MqttWebSocketPacketCodec.IncomingPacket.ConnAck)
        assertEquals(0, (firstPackets[0] as MqttWebSocketPacketCodec.IncomingPacket.ConnAck).returnCode)
        assertTrue(firstPackets[1] is MqttWebSocketPacketCodec.IncomingPacket.SubAck)
        assertTrue(leftover1.isNotEmpty())

        val (secondPackets, leftover2) = MqttWebSocketPacketCodec.decodeIncomingPackets(leftover1 + chunk2)
        assertEquals(1, secondPackets.size)
        assertEquals(0, leftover2.size)
        val parsedPub = secondPackets[0] as MqttWebSocketPacketCodec.IncomingPacket.Publish
        assertEquals("zenithmovies/wt/v1/abc/events", parsedPub.topic)
        assertEquals(1, parsedPub.qos)
        assertTrue(parsedPub.retain)
        assertEquals(42, parsedPub.packetId)
        assertEquals("""{"v":1,"kind":"play","posMs":12000}""", parsedPub.payload.toString(Charsets.UTF_8))
    }

    @Test
    fun `title change wire roundtrip and media comparison detect different titles cleanly`() {
        val avengers = WatchTogetherMediaPayload(
            tmdbId = 299534,
            title = "Avengers: Endgame",
            cleanTitle = "Avengers: Endgame",
            isTv = false
        )
        val spiderMan = WatchTogetherMediaPayload(
            tmdbId = 634649,
            title = "Spider-Man: No Way Home",
            cleanTitle = "Spider-Man: No Way Home",
            isTv = false
        )
        assertTrue(avengers.sameTitleAs(avengers.copy(title = "Avengers: Endgame (4K)")))
        assertFalse(avengers.sameTitleAs(spiderMan))

        val titleSwitchMsg = WatchTogetherWireMessage(
            kind = "title_change",
            seq = 22L,
            actionId = "tc_1",
            senderId = "host1",
            senderName = "Oam",
            isPlaying = true,
            posMs = 0L,
            media = spiderMan
        )
        val decoded = WatchTogetherRoomCodec.decodeWireMessage(WatchTogetherRoomCodec.encodeWireMessage(titleSwitchMsg))
        assertNotNull(decoded)
        assertEquals("title_change", decoded?.kind)
        assertEquals(634649, decoded?.media?.tmdbId)
        assertEquals("Spider-Man: No Way Home", decoded?.media?.cleanTitle)
    }

    @Test
    fun `mqtt connect packet with last will sets will flag cleanly`() {
        val willTopic = "zenithmovies/wt/v1/abc/events"
        val willPayload = """{"v":1,"kind":"end","senderId":"peer1"}""".toByteArray(Charsets.UTF_8)
        val connectBytes = MqttWebSocketPacketCodec.encodeConnect(
            clientId = "zm_lwt_1",
            keepAliveSec = 25,
            willTopic = willTopic,
            willPayload = willPayload
        )
        assertEquals(0x10, connectBytes[0].toInt() and 0xFF)
        // Remaining length byte at index 1 (or 1..2), connect flags follow "MQTT" (6 bytes) + level(1) = offset +7
        val connectFlags = connectBytes[9].toInt() and 0xFF
        assertEquals(0x06, connectFlags) // CleanSession(0x02) + WillFlag(0x04)
    }
}
