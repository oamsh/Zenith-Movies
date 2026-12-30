package com.oam.zenithmovies.watchtogether

import java.io.ByteArrayOutputStream

/**
 * Lightweight, zero-dependency MQTT 3.1.1 binary packet encoder/decoder used over
 * OkHttp TLS WebSockets (`Sec-WebSocket-Protocol: mqtt`).
 */
object MqttWebSocketPacketCodec {

    sealed interface IncomingPacket {
        data class ConnAck(val sessionPresent: Boolean, val returnCode: Int) : IncomingPacket
        data class SubAck(val packetId: Int, val returnCodes: List<Int>) : IncomingPacket
        data class Publish(
            val topic: String,
            val payload: ByteArray,
            val qos: Int,
            val retain: Boolean,
            val packetId: Int?
        ) : IncomingPacket
        data class PubAck(val packetId: Int) : IncomingPacket
        data object PingResp : IncomingPacket
        data class Other(val packetType: Int) : IncomingPacket
    }

    fun encodeConnect(
        clientId: String,
        keepAliveSec: Int = 25,
        willTopic: String? = null,
        willPayload: ByteArray? = null
    ): ByteArray {
        val hasWill = !willTopic.isNullOrBlank() && willPayload != null
        val connectFlags = if (hasWill) 0x06 else 0x02 // Clean Session = 1, optional LWT (QoS 0, retain 0)
        val body = ByteArrayOutputStream().apply {
            writeMqttString("MQTT")
            write(0x04) // Protocol Level 4 (MQTT 3.1.1)
            write(connectFlags)
            write((keepAliveSec ushr 8) and 0xFF)
            write(keepAliveSec and 0xFF)
            writeMqttString(clientId)
            if (hasWill && willPayload != null) {
                writeMqttString(willTopic)
                write((willPayload.size ushr 8) and 0xFF)
                write(willPayload.size and 0xFF)
                write(willPayload)
            }
        }.toByteArray()
        return buildPacket(headerByte = 0x10, body = body)
    }

    fun encodeSubscribe(packetId: Int, topicFilter: String, qos: Int = 1): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write((packetId ushr 8) and 0xFF)
            write(packetId and 0xFF)
            writeMqttString(topicFilter)
            write(qos and 0x03)
        }.toByteArray()
        // MQTT 3.1.1 requires fixed header bits 3..0 of SUBSCRIBE to be 0010 (0x82)
        return buildPacket(headerByte = 0x82, body = body)
    }

    fun encodePublish(
        topic: String,
        payload: ByteArray,
        qos: Int = 0,
        retain: Boolean = false,
        packetId: Int = 1
    ): ByteArray {
        val cleanQos = qos.coerceIn(0, 1)
        val flags = ((cleanQos and 0x03) shl 1) or (if (retain) 0x01 else 0x00)
        val headerByte = 0x30 or flags
        val body = ByteArrayOutputStream().apply {
            writeMqttString(topic)
            if (cleanQos > 0) {
                write((packetId ushr 8) and 0xFF)
                write(packetId and 0xFF)
            }
            write(payload)
        }.toByteArray()
        return buildPacket(headerByte = headerByte, body = body)
    }

    fun encodePubAck(packetId: Int): ByteArray = byteArrayOf(
        0x40,
        0x02,
        ((packetId ushr 8) and 0xFF).toByte(),
        (packetId and 0xFF).toByte()
    )

    fun encodePingReq(): ByteArray = byteArrayOf(0xC0.toByte(), 0x00)

    fun encodeDisconnect(): ByteArray = byteArrayOf(0xE0.toByte(), 0x00)

    /**
     * Decodes all complete MQTT packets from [buffer], returning `(decodedPackets, leftoverTrailingBytes)`
     * so partial WebSocket frames can be buffered safely across reads.
     */
    fun decodeIncomingPackets(buffer: ByteArray): Pair<List<IncomingPacket>, ByteArray> {
        val packets = mutableListOf<IncomingPacket>()
        var offset = 0

        while (offset < buffer.size) {
            if (offset + 2 > buffer.size) break
            val header = buffer[offset].toInt() and 0xFF
            val packetType = (header ushr 4) and 0x0F

            // Decode variable-byte Remaining Length
            var multiplier = 1
            var remainingLength = 0
            var lengthBytes = 0
            var incompleteLength = false
            while (true) {
                val pos = offset + 1 + lengthBytes
                if (pos >= buffer.size) {
                    incompleteLength = true
                    break
                }
                val encodedByte = buffer[pos].toInt() and 0xFF
                remainingLength += (encodedByte and 0x7F) * multiplier
                lengthBytes++
                if ((encodedByte and 0x80) == 0) break
                multiplier *= 128
                if (lengthBytes >= 4) {
                    // Malformed length; drop buffer to resync
                    return packets to ByteArray(0)
                }
            }
            if (incompleteLength) break

            val totalPacketLen = 1 + lengthBytes + remainingLength
            if (offset + totalPacketLen > buffer.size) break

            val bodyStart = offset + 1 + lengthBytes
            val bodyEnd = bodyStart + remainingLength
            val packet = parseBody(header, packetType, buffer, bodyStart, bodyEnd)
            packets.add(packet)
            offset = bodyEnd
        }

        val leftover = if (offset < buffer.size) buffer.copyOfRange(offset, buffer.size) else ByteArray(0)
        return packets to leftover
    }

    private fun parseBody(
        header: Int,
        packetType: Int,
        buffer: ByteArray,
        start: Int,
        end: Int
    ): IncomingPacket {
        return when (packetType) {
            2 -> { // CONNACK
                if (end - start >= 2) {
                    val sessionPresent = (buffer[start].toInt() and 0x01) != 0
                    val returnCode = buffer[start + 1].toInt() and 0xFF
                    IncomingPacket.ConnAck(sessionPresent, returnCode)
                } else {
                    IncomingPacket.Other(packetType)
                }
            }
            3 -> { // PUBLISH
                val qos = (header ushr 1) and 0x03
                val retain = (header and 0x01) != 0
                if (end - start < 2) return IncomingPacket.Other(packetType)
                val topicLen = ((buffer[start].toInt() and 0xFF) shl 8) or (buffer[start + 1].toInt() and 0xFF)
                val topicStart = start + 2
                val topicEnd = topicStart + topicLen
                if (topicEnd > end) return IncomingPacket.Other(packetType)
                val topic = String(buffer, topicStart, topicLen, Charsets.UTF_8)
                var payloadStart = topicEnd
                var packetId: Int? = null
                if (qos > 0) {
                    if (payloadStart + 2 > end) return IncomingPacket.Other(packetType)
                    packetId = ((buffer[payloadStart].toInt() and 0xFF) shl 8) or
                        (buffer[payloadStart + 1].toInt() and 0xFF)
                    payloadStart += 2
                }
                val payload = buffer.copyOfRange(payloadStart, end)
                IncomingPacket.Publish(topic, payload, qos, retain, packetId)
            }
            4 -> { // PUBACK
                if (end - start >= 2) {
                    val pid = ((buffer[start].toInt() and 0xFF) shl 8) or (buffer[start + 1].toInt() and 0xFF)
                    IncomingPacket.PubAck(pid)
                } else {
                    IncomingPacket.Other(packetType)
                }
            }
            9 -> { // SUBACK
                if (end - start >= 3) {
                    val pid = ((buffer[start].toInt() and 0xFF) shl 8) or (buffer[start + 1].toInt() and 0xFF)
                    val codes = (start + 2 until end).map { buffer[it].toInt() and 0xFF }
                    IncomingPacket.SubAck(pid, codes)
                } else {
                    IncomingPacket.Other(packetType)
                }
            }
            13 -> IncomingPacket.PingResp
            else -> IncomingPacket.Other(packetType)
        }
    }

    private fun buildPacket(headerByte: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(body.size + 5)
        out.write(headerByte)
        var x = body.size
        do {
            var digit = x % 128
            x /= 128
            if (x > 0) digit = digit or 0x80
            out.write(digit)
        } while (x > 0)
        out.write(body)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeMqttString(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        write((bytes.size ushr 8) and 0xFF)
        write(bytes.size and 0xFF)
        write(bytes)
    }
}
