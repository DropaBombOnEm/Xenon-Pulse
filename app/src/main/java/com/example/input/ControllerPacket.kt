package com.example.input

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Wire format of the Xenon Pulse remote-input protocol v1 (docs/remote-control.md): a fixed 32-byte,
 * little-endian UDP datagram. The console plugin mirrors this layout exactly.
 *
 *  0  magic "XPAD"   4  version=1   5  type   6  player(0-3)   7  flags(bit0 = authenticated)
 *  8  seq u32        12 buttons u16  14 LT u8  15 RT u8
 * 16  LX i16  18 LY i16  20 RX i16  22 RY i16
 * 24  tag[8] = first 8 bytes of HMAC-SHA256(secret, bytes 0..23), zeros when unauthenticated
 */
object ControllerPacket {
  const val SIZE = 32
  const val VERSION = 1
  const val TYPE_STATE = 0
  const val TYPE_HELLO = 1
  const val TYPE_ACK = 2
  /** Asks the plugin to open the Guide for [player]; the pad state cannot carry it (docs/remote-control.md). */
  const val TYPE_GUIDE = 3
  /** Console to phone: motor speeds for [Decoded.player]. Left u16 at byte 12, right u16 at byte 16 (little-endian). */
  const val TYPE_RUMBLE = 4
  const val FLAG_AUTH = 1
  /**
   * Built-in key, the same in every copy of the app and plugin so nothing needs setting up. It keeps stray and casual packets
   * out; it is NOT secret (it is in the source), so it does not stop someone who targets you on purpose.
   */
  const val DEFAULT_SECRET = "xenon-pulse-remote-v1"
  private val MAGIC = byteArrayOf('X'.code.toByte(), 'P'.code.toByte(), 'A'.code.toByte(), 'D'.code.toByte())

  data class Decoded(val type: Int, val player: Int, val seq: Long, val state: ControllerState, val authenticated: Boolean)

  fun encode(
      type: Int,
      player: Int,
      seq: Long,
      state: ControllerState,
      secret: String,
  ): ByteArray {
    val buf = ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN)
    buf.put(MAGIC)
    buf.put(VERSION.toByte())
    buf.put(type.toByte())
    buf.put(player.coerceIn(0, 3).toByte())
    buf.put((if (secret.isNotEmpty()) FLAG_AUTH else 0).toByte())
    buf.putInt(seq.toInt())
    buf.putShort(state.buttons.toShort())
    buf.put(state.leftTrigger.coerceIn(0, 255).toByte())
    buf.put(state.rightTrigger.coerceIn(0, 255).toByte())
    buf.putShort(state.leftX.coerceIn(-32768, 32767).toShort())
    buf.putShort(state.leftY.coerceIn(-32768, 32767).toShort())
    buf.putShort(state.rightX.coerceIn(-32768, 32767).toShort())
    buf.putShort(state.rightY.coerceIn(-32768, 32767).toShort())
    val bytes = buf.array()
    if (secret.isNotEmpty()) tag(bytes, secret).copyInto(bytes, 24)
    return bytes
  }

  /** Returns null for anything that is not a valid v1 packet (or, with a [secret], has a bad tag). */
  fun decode(data: ByteArray, length: Int = data.size, secret: String = ""): Decoded? {
    if (length != SIZE) return null
    for (i in 0..3) if (data[i] != MAGIC[i]) return null
    if (data[4].toInt() != VERSION) return null
    val authed = (data[7].toInt() and FLAG_AUTH) != 0
    if (secret.isNotEmpty()) {
      if (!authed || !tag(data, secret).contentEquals(data.copyOfRange(24, 32))) return null
    }
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val state =
        ControllerState(
            buttons = buf.getShort(12).toInt() and 0xFFFF,
            leftTrigger = data[14].toInt() and 0xFF,
            rightTrigger = data[15].toInt() and 0xFF,
            leftX = buf.getShort(16).toInt(),
            leftY = buf.getShort(18).toInt(),
            rightX = buf.getShort(20).toInt(),
            rightY = buf.getShort(22).toInt(),
        )
    return Decoded(
        type = data[5].toInt() and 0xFF,
        player = data[6].toInt() and 0xFF,
        seq = buf.getInt(8).toLong() and 0xFFFFFFFFL,
        state = state,
        authenticated = authed,
    )
  }

  private fun tag(packet: ByteArray, secret: String): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    mac.update(packet, 0, 24)
    return mac.doFinal().copyOf(8)
  }
}
