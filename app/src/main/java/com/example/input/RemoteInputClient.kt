package com.example.input

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RemoteLink {
  /** Not sending. */
  IDLE,
  /** Sending hellos; the console has not answered, so the plugin is probably not loaded. */
  WAITING,
  /** The console plugin acknowledged us. */
  CONNECTED,
}

/**
 * Streams controller state to the console plugin over UDP: ~65 Hz while anything changes (each change is
 * sent again on the next two ticks, so a dropped press or release is repaired within ~30 ms), 10 Hz
 * keep-alive otherwise, and neutral packets on stop so a stuck stick cannot outlive the screen.
 */
class RemoteInputClient(private val scope: CoroutineScope) {
  companion object {
    /** Loop tick, about 65 Hz. */
    const val SEND_INTERVAL_MS = 15L
    /** Extra sends of a changed state, on the following ticks. */
    const val CHANGE_REPEATS = 2
    const val KEEP_ALIVE_MS = 100L

    /** Whether a pad's state goes out on this tick. */
    fun shouldSend(changed: Boolean, repeatsLeft: Int, sinceLastMs: Long) =
        changed || repeatsLeft > 0 || sinceLastMs >= KEEP_ALIVE_MS
  }

  private val states = AtomicReferenceArray<ControllerState>(4)
  private val _link = MutableStateFlow(RemoteLink.IDLE)
  val link: StateFlow<RemoteLink> = _link

  private var sendJob: Job? = null
  private var recvJob: Job? = null
  private var socket: DatagramSocket? = null

  @Volatile private var lastAckMs = 0L
  /** Bit n set: player n is present and gets state and keep-alive packets. Others are not sent at all. */
  @Volatile private var activeSlots = 1

  /** Called on the receive thread with (player, left motor, right motor), each speed 0..65535. */
  @Volatile var onRumble: ((Int, Int, Int) -> Unit)? = null

  fun setActiveSlots(mask: Int) { activeSlots = mask and 0xF }
  private val guideSeq = java.util.concurrent.atomic.AtomicLong(2_000_000L)

  init {
    for (i in 0 until 4) states.set(i, ControllerState.NEUTRAL)
  }

  /** Latest state for [player]; sent on the next tick. */
  fun update(player: Int, state: ControllerState) {
    states.set(player.coerceIn(0, 3), state)
  }

  fun start(host: String, port: Int, secret: String) {
    stop()
    val sock = DatagramSocket().apply { soTimeout = 250 }
    socket = sock
    _link.value = RemoteLink.WAITING
    lastAckMs = 0L
    val address = InetAddress.getByName(host)
    target = Target(address, port, secret)
    var seq = 0L
    val startedMs = System.currentTimeMillis()
    sendJob =
        scope.launch(Dispatchers.IO) {
          val last = arrayOfNulls<ControllerState>(4)
          val lastSent = LongArray(4)
          val repeatsLeft = IntArray(4)
          var lastHello = 0L
          while (isActive) {
            val now = System.currentTimeMillis()
            if (now - lastHello >= 1000) {
              lastHello = now
              send(sock, address, port, ControllerPacket.encode(ControllerPacket.TYPE_HELLO, 0, seq++, ControllerState.NEUTRAL, secret))
            }
            for (p in 0 until 4) {
              val s = states.get(p)
              val changed = s != last[p]
              if (changed) repeatsLeft[p] = CHANGE_REPEATS
              if (shouldSend(changed, repeatsLeft[p], now - lastSent[p])) {
                // Only the active pad slots keep alive; an untouched slot is just neutral.
                if ((activeSlots shr p) and 1 != 0) {
                  send(sock, address, port, ControllerPacket.encode(ControllerPacket.TYPE_STATE, p, seq++, s, secret))
                  if (!changed && repeatsLeft[p] > 0) repeatsLeft[p]--
                  last[p] = s
                  lastSent[p] = now
                }
              }
            }
            _link.value =
                if (lastAckMs != 0L && now - lastAckMs < 3000) RemoteLink.CONNECTED else RemoteLink.WAITING
            // A socket bound to a Wi-Fi that dropped and came back keeps "sending" into nothing. Without an ack for 6 s, start
            // over with a fresh socket (at most once every 6 s: the new session's clock starts again).
            if (now - maxOf(lastAckMs, startedMs) > 6000) {
              scope.launch(Dispatchers.IO) { start(host, port, secret) }
              return@launch
            }
            delay(SEND_INTERVAL_MS)
          }
        }
    recvJob =
        scope.launch(Dispatchers.IO) {
          val buf = ByteArray(64)
          while (isActive) {
            try {
              val pkt = DatagramPacket(buf, buf.size)
              sock.receive(pkt)
              val d = ControllerPacket.decode(buf, pkt.length, secret)
              if (d != null && d.type == ControllerPacket.TYPE_ACK) lastAckMs = System.currentTimeMillis()
              if (d != null && d.type == ControllerPacket.TYPE_RUMBLE) {
                lastAckMs = System.currentTimeMillis() // the plugin is plainly alive
                onRumble?.invoke(d.player.coerceIn(0, 3), d.state.buttons and 0xFFFF, d.state.leftX and 0xFFFF)
              }
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) {
              if (!isActive || sock.isClosed) break
            }
          }
        }
  }

  /**
   * Opens the Guide on the console. The Guide button is not part of the pad state games read, so it goes as its own
   * packet. Sent twice (UDP) - the plugin ignores a second one within 2 s.
   */
  fun sendGuide(player: Int) {
    val sock = socket ?: return
    val t = target ?: return
    scope.launch(Dispatchers.IO) {
      repeat(2) {
        send(sock, t.address, t.port,
            ControllerPacket.encode(ControllerPacket.TYPE_GUIDE, player, guideSeq.incrementAndGet(), ControllerState.NEUTRAL, t.secret))
      }
    }
  }

  fun stop() {
    val sock = socket
    val target = target
    sendJob?.cancel()
    recvJob?.cancel()
    sendJob = null
    recvJob = null
    socket = null
    for (i in 0 until 4) states.set(i, ControllerState.NEUTRAL)
    _link.value = RemoteLink.IDLE
    if (sock == null) return
    // Release every input on the console before closing, so nothing stays held after we leave.
    scope.launch(Dispatchers.IO) {
      if (target != null) {
        repeat(3) { round ->
          for (p in 0 until 4) {
            send(sock, target.address, target.port,
                ControllerPacket.encode(ControllerPacket.TYPE_STATE, p, 1_000_000L + round * 4 + p, ControllerState.NEUTRAL, target.secret))
          }
        }
      }
      sock.close()
    }
  }

  private class Target(val address: InetAddress, val port: Int, val secret: String)

  private var target: Target? = null

  private fun send(sock: DatagramSocket, address: InetAddress, port: Int, bytes: ByteArray) {
    runCatching { sock.send(DatagramPacket(bytes, bytes.size, address, port)) }
  }
}
