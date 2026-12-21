// xpad.c - Xenon Pulse remote-input plugin for the Xbox 360, built with xsdk (https://github.com/xenosworks/xsdk).
//
// STATUS: UNTESTED. Never compiled and never run on a console. Read README.md before using it.
//
// What it does
//   1. plugin_main() runs on the plugin's own system thread and listens for UDP packets (protocol v1,
//      docs/remote-control.md) on XPAD_PORT.
//   2. It hooks xam.xex export 401 (XamInputGetState) by rewriting that module's export address table, as DashLaunch's
//      swap_dll does for XamSwapDisc. Titles launched after this plugin loads resolve their imports through the table,
//      so they see the hook; titles already running do not.
//   3. The hook calls the real function, then merges the phone's state for that player on top (or presents a virtual
//      pad when no physical one is connected). With no packet for 250 ms the phone's state goes neutral.
//
// Every layout assumption below (LDR entry, XEX header, export table) is checked before anything is written; if a
// check fails the hook is not installed and the reason goes to the log. Nothing here can be assumed to work until you
// have read that log on your console.
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "xsdk/kernel.h"
#include "xsdk/plugin.h"

#ifndef XPAD_PORT
#define XPAD_PORT 7301
#endif
// Built-in key, identical to ControllerPacket.DEFAULT_SECRET in the app so no setup is needed. Not a real secret (it is in the
// source); override with -DXPAD_SECRET=\"...\"; a custom key must also be changed in the app's ControllerPacket.DEFAULT_SECRET.
#ifndef XPAD_SECRET
#define XPAD_SECRET "xenon-pulse-remote-v1"
#endif
// 0 = listener only; never touch xam. Set -DXPAD_HOOK=1 to install the input hook.
#ifndef XPAD_HOOK
#define XPAD_HOOK 1
#endif
// 1 = act on "open Guide" packets (type 3). Unverified signature: see docs/remote-control.md.
#ifndef XPAD_GUIDE
#define XPAD_GUIDE 1
#endif
// Base priority request for the listener thread (-16..16); 0 leaves it alone.
// Needed: while the Guide or Aurora is polling XamInputGetState thousands of times a second, a normal-priority listener is
// starved and the phone stops controlling them (tested: 0 broke Aurora control and froze the console on disconnect).
#ifndef XPAD_PRIORITY
#define XPAD_PRIORITY 15
#endif
// 1 = open a listener on every system notification and log them (a capture aid). Off by default: it is a permanent extra
// consumer of the system's notification queue, and it stops draining after 120 entries.
#ifndef XPAD_NOTIFY_LOG
#define XPAD_NOTIFY_LOG 0
#endif
// How long to wait for the console's own network stack to start before starting it from the plugin. Calling XNetStartup
// on the system context ourselves can fix its settings before the system sets them up, so we only do it as a last resort.
// 1 = never start the stack unless the socket fails for XPAD_NET_WAIT_MS; 0 = always start it first (the original behaviour).
#ifndef XPAD_NET_PASSIVE
#define XPAD_NET_PASSIVE 1
#endif
#ifndef XPAD_NET_WAIT_MS
#define XPAD_NET_WAIT_MS 120000
#endif
// 1 = patch XamInputGetState in place (catches xam's own callers, such as the Guide, and titles already running);
// 0 = only rewrite xam's export table (catches titles loaded after the hook).
#ifndef XPAD_INLINE
#define XPAD_INLINE 1
#endif
// How long after load the plugin waits before opening its socket and patching xam. Earlier boots froze when xam was probed too
// soon after load, and a socket opened before the network is up never receives; see the one-off reopen in plugin_main.
#ifndef XPAD_START_DELAY_MS
#define XPAD_START_DELAY_MS 3000
#endif
#ifndef XPAD_LOG_PATH
#define XPAD_LOG_PATH "\\Device\\Harddisk0\\Partition1\\xpad.log"
#endif

// ---- memory helpers (newlib is not linked into a plugin) -------------------------------------------------------
// Weak, so libxsdk_plugin.a's own copies win if it has them and nothing clashes if it doesn't.
__attribute__((weak)) void *memcpy(void *dst, const void *src, size_t n)
{
	uint8_t *d = dst;
	const uint8_t *s = src;
	while (n--)
		*d++ = *s++;
	return dst;
}
__attribute__((weak)) void *memset(void *dst, int value, size_t n)
{
	uint8_t *d = dst;
	while (n--)
		*d++ = (uint8_t)value;
	return dst;
}
__attribute__((weak)) int memcmp(const void *a, const void *b, size_t n)
{
	const uint8_t *x = a, *y = b;
	for (; n; --n, ++x, ++y)
		if (*x != *y)
			return *x - *y;
	return 0;
}
static size_t xp_strlen(const char *s)
{
	size_t n = 0;
	while (s[n])
		++n;
	return n;
}

#include "sha256.h"

// ---- wire format ---------------------------------------------------------------------------------------------
enum {
	PACKET_BYTES = 32,
	TAG_OFFSET = 24,
	TAG_BYTES = 8,
	TYPE_STATE = 0,
	TYPE_HELLO = 1,
	TYPE_ACK = 2,
	TYPE_GUIDE = 3,
	TYPE_RUMBLE = 4, // console -> phone: motor speeds for a player
	XAM_SHOW_GUIDE_UI_ORDINAL = 772, // verified in xkelib export lists and Xenia's table; the signature is NOT verified
	FLAG_AUTH = 1,
	NEUTRAL_AFTER_100NS = 2500000, // 250 ms
	XAM_INPUT_GET_STATE_ORDINAL = 401,
	ERROR_SUCCESS_ = 0,
};

static uint16_t rd16(const uint8_t *p) { return (uint16_t)(p[0] | (p[1] << 8)); }
static uint32_t rd32(const uint8_t *p) { return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24); }

typedef struct {
	volatile uint32_t buttons;
	volatile uint32_t lt, rt;
	volatile int32_t lx, ly, rx, ry;
	volatile uint32_t seq;
	// Counts changes of the pad *state* only (not packets). Titles watch packet_number to spot new input, so it must not move on
	// the phone's 10 Hz keep-alive packets, or a quick tap looks like two presses.
	volatile uint32_t change;
	volatile uint64_t last;
	volatile uint32_t active;
} Slot;

// Event trace for finding double inputs: what the phone sent (type 1) and which keystrokes were handed to titles (type 2).
// Hooks only store here; the main loop writes it to the log. Capped so a long session cannot fill the disk.
// Only compiled in with -DXPAD_TRACE (debug build); the normal build has no tracing.
#ifdef XPAD_TRACE
#define TRACE_MAX 400
static volatile uint32_t trace_n, trace_ev[TRACE_MAX][5];
static void trace_add(uint32_t type, uint32_t a, uint32_t b, uint32_t c)
{
	uint64_t t;
	KeQuerySystemTime(&t);
	const uint32_t i = trace_n;
	if (i >= TRACE_MAX) return;
	trace_ev[i][0] = type; trace_ev[i][1] = (uint32_t)(t / 10000ull); trace_ev[i][2] = a; trace_ev[i][3] = b; trace_ev[i][4] = c;
	trace_n = i + 1;
}
#else
#define trace_add(type, a, b, c) ((void)0)
#endif
static Slot slots[4];
// Rumble: titles set motor speeds through XamInputSetState; the hook records them and the listener thread forwards changes
// (and a refresh every 200 ms while a motor runs) to the phone that last talked to us.
static volatile uint16_t rumble_l[4], rumble_r[4];
static volatile uint32_t rumble_dirty, rumble_seq;
static uint64_t rumble_sent[4];
static volatile uint32_t g_client_valid;
static volatile uint64_t g_client_seen;
static uint8_t g_client_raw[16]; // the phone's sockaddr, copied byte for byte
// A short synthetic button press for one user, used to close the Guide (see show_guide).
static volatile uint64_t pulse_until[4];
static volatile uint32_t ever_rx; // a valid-size packet has arrived at least once
static volatile uint32_t caller_addr[16], caller_count[16], caller_pulsed[16], caller_user[16], caller_flags[16]; // distinct pollers: thread, user, flags
static volatile uint32_t pulse_caller_log; // last system caller that got a pulse (reported by the listener)
static volatile uint32_t pulse_buttons[4];
static volatile uint32_t diag_n, diag_user[24], diag_flags[24], diag_rc[24], diag_caller[24], diag_logged, hook_any;
static volatile uint32_t hook_calls[4], hook_injected[4], state_pkts[4], last_buttons[4];

static const char secret[] = XPAD_SECRET;

static bool tag_ok(const uint8_t *p)
{
	if (secret[0] == 0)
		return true;
	if (!(p[7] & FLAG_AUTH))
		return false;
	uint8_t full[32];
	hmac_sha256((const uint8_t *)secret, xp_strlen(secret), p, TAG_OFFSET, full);
	uint8_t diff = 0;
	for (int i = 0; i < TAG_BYTES; ++i)
		diff |= (uint8_t)(full[i] ^ p[TAG_OFFSET + i]);
	return diff == 0;
}

// ---- sockets: XAM's, as xsdk's src/socket.c uses them ----------------------------------------------------------
enum {
	AF_INET_ = 2,
	SOCK_DGRAM_ = 2,
	IPPROTO_UDP_ = 17,
	SOL_SOCKET_ = 0xFFFF,
	SO_RCVTIMEO_ = 0x1006,
	OPTION_MARK_INSECURE = 0x5801,
	WINSOCK_VERSION = 0x0202,
};
typedef struct {
	uint16_t family;
	uint16_t port; // network order = big-endian = native here
	uint32_t addr;
	uint8_t zero[8];
} SockAddrIn;

// Network context. 2 is the system application's, separate from a title's, so a title starting or stopping its own
// network does not tear this socket down. Falls back to 1 (title) if the system context refuses.
static uint32_t g_caller = 2;

static void sleep_ms(int32_t ms)
{
	const int64_t interval = -(int64_t)ms * 10000;
	KeDelayExecutionThread(USER_MODE, 0, &interval);
}

static int32_t open_socket(void)
{
	static uint8_t wsadata[400];
	static bool started;
	static uint64_t first_try;
	const uint8_t params[13] = { [0] = 13, [2] = 8, [3] = 8, [4] = 16, [5] = 16 };
	// Passive first: if the system has already started its own network on this context, just use it and change nothing.
	// Only after XPAD_NET_WAIT_MS of the socket not working do we start the stack ourselves.
#if !XPAD_NET_PASSIVE
	if (!started) { // original behaviour: always start the stack on this context first
		NetDll_XNetStartup(g_caller, params);
		NetDll_WSAStartup(g_caller, WINSOCK_VERSION, wsadata);
		started = true;
	}
#endif
	int32_t s = NetDll_socket(g_caller, AF_INET_, SOCK_DGRAM_, IPPROTO_UDP_);
	if (s < 0 && !started) {
		uint64_t now;
		KeQuerySystemTime(&now);
		if (!first_try)
			first_try = now;
		if (now - first_try < (uint64_t)XPAD_NET_WAIT_MS * 10000ull)
			return -1; // the caller retries every 2 s
		xsdk_plugin_log("xpad: system network not up after %d ms; starting it from the plugin", (int)XPAD_NET_WAIT_MS);
		NetDll_XNetStartup(g_caller, params);
		NetDll_WSAStartup(g_caller, WINSOCK_VERSION, wsadata);
		started = true;
		s = NetDll_socket(g_caller, AF_INET_, SOCK_DGRAM_, IPPROTO_UDP_);
	}
	if (s < 0 && g_caller != 1) { // the system context refused: use the title's, as xsdk's own sockets do
		xsdk_plugin_log("xpad: caller %u refused (%d); falling back to title context", (unsigned)g_caller, (int)NetDll_WSAGetLastError());
		g_caller = 1;
		NetDll_XNetStartup(g_caller, params);
		NetDll_WSAStartup(g_caller, WINSOCK_VERSION, wsadata);
		s = NetDll_socket(g_caller, AF_INET_, SOCK_DGRAM_, IPPROTO_UDP_);
	}
	if (s < 0)
		return -1;
	const uint32_t on = 1;
	NetDll_setsockopt(g_caller, s, SOL_SOCKET_, OPTION_MARK_INSECURE, &on, sizeof(on));
	SockAddrIn a;
	memset(&a, 0, sizeof(a));
	a.family = AF_INET_;
	a.port = (uint16_t)XPAD_PORT;
	a.addr = 0;
	if (NetDll_bind(g_caller, s, &a, sizeof(a)) != 0) {
		NetDll_closesocket(g_caller, s);
		return -1;
	}
	const uint32_t timeout_ms = 100;
	NetDll_setsockopt(g_caller, s, SOL_SOCKET_, SO_RCVTIMEO_, &timeout_ms, sizeof(timeout_ms));
	return s;
}

#if XPAD_GUIDE
// Opens the Guide for `user` by calling xam's XamShowGuideUI (ordinal 772). Assumed to take the user index first, like the
// XDK's XShowGuideUI; two zero arguments follow in case it takes more. Once per 2 s; the result goes to the log.
// Tells the system "the set of pads changed", as plugging one in does. With no real pad, titles and the dashboard scan
// once at launch, find nothing and then wait for this instead of polling. xam ordinal 654 (0x28E) is XNotifyBroadcast
// (xenia xam_table.inc); the (id, param) signature and XN_SYS_INPUTDEVICESCHANGED = 0x12 are from memory of the XDK, so
// the call is logged and rate-limited.
#ifndef XPAD_NOTIFY
#define XPAD_NOTIFY 1
#endif
static void announce_pad(uint32_t user)
{
#if XPAD_NOTIFY
	static uint64_t last_notify;
	uint64_t now;
	KeQuerySystemTime(&now);
	if (last_notify && now - last_notify < 30000000ull) // at most once per 3 s
		return;
	last_notify = now;
	HANDLE xam = 0;
	void *fn = NULL;
	if (XexGetModuleHandle("xam.xex", &xam) != 0 || !xam || XexGetProcedureAddress(xam, 654, &fn) < 0 || !fn) {
		xsdk_plugin_log("xpad: notify: XNotifyBroadcast not found");
		return;
	}
	((void (*)(uint32_t, uint32_t))fn)(0x12, 0);
	xsdk_plugin_log("xpad: notify: input devices changed broadcast for user %u", (unsigned)user);
#else
	(void)user;
#endif
}

// A real pad's input resets the console's inactivity timer (screen dimming, screen saver, auto shutoff); a phone's does not, so
// the console dims while the phone is being used. XamResetInactivity (xam ordinal 0x1A1, no arguments) is that reset. Called
// at most once a second, and only when the phone's pad state really changed.
#define XAM_RESET_INACTIVITY_ORDINAL 0x1A1
static volatile uint32_t wake_calls, wake_real, change_count, resume_count; // for the stats line: how often the phone's state "changed"
static void wake_console(void)
{
	++wake_calls;
	static uint64_t last;
	static void *fn;
	static uint32_t tried, logged;
	uint64_t now;
	KeQuerySystemTime(&now);
	if (last && now - last < (uint64_t)10000000) // 1 s
		return;
	last = now;
	if (!fn && tried < 3) {
		++tried;
		HANDLE xam = 0;
		if (XexGetModuleHandle("xam.xex", &xam) != 0 || !xam || XexGetProcedureAddress(xam, XAM_RESET_INACTIVITY_ORDINAL, &fn) < 0 || !fn || !MmIsAddressValid(fn)) {
			fn = NULL;
			xsdk_plugin_log("xpad: wake: XamResetInactivity not resolved (try %u)", (unsigned)tried);
			return;
		}
		xsdk_plugin_log("xpad: wake: XamResetInactivity at %08x", (unsigned)(uintptr_t)fn);
	}
	if (!fn)
		return;
	((void (*)(void))fn)();
	++wake_real;
	if (logged < 3) {
		++logged;
		xsdk_plugin_log("xpad: wake: called XamResetInactivity (%u)", (unsigned)logged);
	}
}

static void show_guide(uint32_t user)
{
	static uint64_t last;
	static uint32_t logged;
	uint64_t now;
	KeQuerySystemTime(&now);
	if (last && now - last < (uint64_t)10000000) // 1 s
		return;
	last = now;
	// A real pad's Guide button is handled inside xam and toggles the Guide; ours can only ask to show it. So if a system
	// UI is already up, close it the way a pad does: a short B press through the hook (the Guide reads input via it).
	const uint32_t ui = XamIsUIActive();
	if (logged < 10)
		xsdk_plugin_log("xpad: guide: XamIsUIActive=%u", (unsigned)ui);
	if (ui && user < 4) {
		pulse_buttons[user] = INPUT_GAMEPAD_B;
		pulse_until[user] = now + (uint64_t)1500000; // 150 ms
		return;
	}
	HANDLE xam = 0;
	void *fn = NULL;
	if (XexGetModuleHandle("xam.xex", &xam) != 0 || !xam || XexGetProcedureAddress(xam, XAM_SHOW_GUIDE_UI_ORDINAL, &fn) < 0 || !fn) {
		if (logged++ < 10)
			xsdk_plugin_log("xpad: guide: cannot resolve xam ordinal 772");
		return;
	}
	if (logged < 10)
		xsdk_plugin_log("xpad: guide: calling %08x(user=%u)", (unsigned)(uintptr_t)fn, (unsigned)user);
	const uint32_t rc = ((uint32_t (*)(uint32_t, uint32_t, uint32_t))fn)(user, 0, 0);
	if (logged++ < 10)
		xsdk_plugin_log("xpad: guide user=%u rc=%08x", (unsigned)user, (unsigned)rc);
}
#endif

static void handle_packet(int32_t s, const uint8_t *p, const SockAddrIn *from)
{
	if (p[0] != 'X' || p[1] != 'P' || p[2] != 'A' || p[3] != 'D' || p[4] != 1 || p[6] > 3 || !tag_ok(p))
		return;
	{ // a valid packet: remember where the phone is, for rumble
		uint64_t t;
		KeQuerySystemTime(&t);
		memcpy(g_client_raw, from, sizeof(g_client_raw));
		g_client_seen = t;
		g_client_valid = 1;
	}
	if (p[5] == TYPE_HELLO) {
		uint8_t ack[PACKET_BYTES];
		memset(ack, 0, sizeof(ack));
		ack[0] = 'X'; ack[1] = 'P'; ack[2] = 'A'; ack[3] = 'D'; ack[4] = 1; ack[5] = TYPE_ACK;
		ack[7] = secret[0] ? FLAG_AUTH : 0;
		if (secret[0]) {
			uint8_t full[32];
			hmac_sha256((const uint8_t *)secret, xp_strlen(secret), ack, TAG_OFFSET, full);
			memcpy(ack + TAG_OFFSET, full, TAG_BYTES);
		}
		NetDll_sendto(g_caller, s, ack, sizeof(ack), 0, from, sizeof(*from));
		return;
	}
#if XPAD_GUIDE
	if (p[5] == TYPE_GUIDE) {
		show_guide(p[6]);
		return;
	}
#endif
	if (p[5] != TYPE_STATE)
		return;
	Slot *slot = &slots[p[6]];
	const uint32_t seq = rd32(p + 8);
	uint64_t seen;
	KeQuerySystemTime(&seen);
	// Out-of-order and replayed packets are dropped, but only while a stream is live: a phone that restarts its app starts
	// counting from zero again, and after 0.5 s of silence the next packet begins a new stream.
	if (slot->active && seen - slot->last < 5000000ull && (int32_t)(seq - slot->seq) <= 0)
		return;
	const bool was_active = slot->active != 0;
	const uint32_t n_buttons = rd16(p + 12), n_lt = p[14], n_rt = p[15];
	const int32_t n_lx = (int16_t)rd16(p + 16), n_ly = (int16_t)rd16(p + 18), n_rx = (int16_t)rd16(p + 20), n_ry = (int16_t)rd16(p + 22);
	const bool changed = !was_active || slot->buttons != n_buttons || slot->lt != n_lt || slot->rt != n_rt ||
		slot->lx != n_lx || slot->ly != n_ly || slot->rx != n_rx || slot->ry != n_ry;
	if (changed) {
		++change_count;
		if (!was_active) {
			++resume_count;
			trace_add(3, 0, 0, seq); // the pad (re)appeared: first packet or after a 250 ms silence
		}
		wake_console();
		slot->change = slot->change + 1;
		trace_add(1, n_buttons | (n_lt << 16) | (n_rt << 24), (uint32_t)(n_lx & 0xFFFF) | ((uint32_t)n_ly << 16), seq);
	}
	slot->seq = seq;
	slot->buttons = n_buttons;
	slot->lt = n_lt;
	slot->rt = n_rt;
	slot->lx = n_lx;
	slot->ly = n_ly;
	slot->rx = n_rx;
	slot->ry = n_ry;
	uint64_t now;
	KeQuerySystemTime(&now);
	slot->last = now;
	slot->active = 1;
	if (!was_active)
		announce_pad(p[6]);
	++state_pkts[p[6]];
	last_buttons[p[6]] = slot->buttons;
}

// ---- the hook --------------------------------------------------------------------------------------------------
typedef uint32_t (*XamInputGetStateFn)(uint32_t, uint32_t, INPUT_STATE *);
static XamInputGetStateFn real_get_state;

static int32_t magnitude(int32_t x, int32_t y) { return (x < 0 ? -x : x) + (y < 0 ? -y : y); }

static bool thread_reads_keystrokes(uint32_t thread, uint64_t now); // defined with the keystroke code below

static uint32_t hooked_get_state(uint32_t user, uint32_t flags, INPUT_STATE *state)
{
	const uint32_t caller = (uint32_t)(uintptr_t)__builtin_return_address(0);
	uint32_t rc = real_get_state(user, flags, state);
	if (state == NULL)
		return rc;
	const uint32_t raw_user = user;
	if (user > 3 && user != 0xFF) { // not a pad index; remember it for the log and leave it alone
		if (diag_n < 24) {
			diag_user[diag_n] = raw_user; diag_flags[diag_n] = flags; diag_rc[diag_n] = rc; diag_caller[diag_n] = caller;
			diag_n = diag_n + 1;
		}
		return rc;
	}
	uint32_t region;
	__asm__ volatile("mr %0, 13" : "=r"(region));
	const uint32_t thread = *(volatile uint32_t *)(uintptr_t)(region + 0x100); // current thread object (xsdk's own method)
	int slot_i = -1;
	for (int i = 0; i < 16; ++i) { // distinct (thread, user, flags) pollers; diagnostics for telling the Guide from a title
		if (caller_addr[i] == thread && caller_user[i] == user && caller_flags[i] == flags) { ++caller_count[i]; slot_i = i; break; }
		if (caller_addr[i] == 0) { caller_addr[i] = thread; caller_user[i] = user; caller_flags[i] = flags; caller_count[i] = 1; slot_i = i; break; }
	}
	if (raw_user == 0xFF) { // XUSER_INDEX_ANY: "any pad". Serve it from the first active phone slot (else player 1).
		user = 0;
		for (uint32_t i = 0; i < 4; ++i)
			if (slots[i].active || pulse_until[i]) { user = i; break; }
		++hook_any;
	}
	++hook_calls[user];
	if (rc != ERROR_SUCCESS_ && diag_n < 24) { // polls the console says have no pad: who asks, with what
		diag_user[diag_n] = raw_user; diag_flags[diag_n] = flags; diag_rc[diag_n] = rc; diag_caller[diag_n] = caller;
		diag_n = diag_n + 1;
	}
	if (pulse_until[user]) {
		uint64_t t;
		KeQuerySystemTime(&t);
		// Only the Guide gets the synthetic press. Observed on this console: a title (Aurora) polls with flags 0; the Guide's own
		// poller appears only while it is open and passes flags with the high bit set (0x80000000). Both come through xam
		// from the same return address, so neither the caller nor the user index tells them apart.
		const bool system_caller = (flags & 0x80000000u) != 0;
		if (t >= pulse_until[user]) {
			pulse_until[user] = 0; // expired
		} else if (system_caller) {
			if (slot_i >= 0)
				++caller_pulsed[slot_i];
			static volatile uint32_t pulse_logged;
			if (pulse_logged < 6) {
				++pulse_logged;
				pulse_caller_log = caller;
			}
			if (rc != ERROR_SUCCESS_) {
				memset(state, 0, sizeof(*state));
				rc = ERROR_SUCCESS_;
			}
			state->gamepad.buttons |= (uint16_t)pulse_buttons[user];
			++state->packet_number;
		}
	}
	Slot *slot = &slots[user];
	if (!slot->active)
		return rc;
	uint64_t now;
	KeQuerySystemTime(&now);
	if (now - slot->last > NEUTRAL_AFTER_100NS) {
		slot->active = 0;
		return rc;
	}
	if (rc != ERROR_SUCCESS_) { // no physical pad: present a virtual one
		memset(state, 0, sizeof(*state));
		rc = ERROR_SUCCESS_;
	}
	// A reader that also takes keystrokes (Aurora, the dashboard) already gets the phone's input as key events; handing it the
	// same press through the polled state as well makes one tap act twice. Such a thread gets keystrokes only.
	if (thread_reads_keystrokes(thread, now))
		return rc;
	++hook_injected[user];
	INPUT_GAMEPAD *g = &state->gamepad;
	g->buttons |= (uint16_t)slot->buttons;
	if (slot->lt > g->left_trigger) g->left_trigger = (uint8_t)slot->lt;
	if (slot->rt > g->right_trigger) g->right_trigger = (uint8_t)slot->rt;
	if (magnitude(slot->lx, slot->ly) > magnitude(g->thumb_lx, g->thumb_ly)) { g->thumb_lx = (int16_t)slot->lx; g->thumb_ly = (int16_t)slot->ly; }
	if (magnitude(slot->rx, slot->ry) > magnitude(g->thumb_rx, g->thumb_ry)) { g->thumb_rx = (int16_t)slot->rx; g->thumb_ry = (int16_t)slot->ry; }
	state->packet_number += slot->change; // titles poll this to see changes: it moves only when the phone's pad state does
	return rc;
}

// Finds xam.xex's export address table and rewrites ordinal 401. Layouts, from xkelib (_kernelext.h):
//   LDR_DATA_TABLE_ENTRY +0x58 XexHeaderBase
//   XEX header: +0x10 security info offset, +0x14 optional-header count, then {id, value} pairs
//   security info +0x15C ExportTableAddress  (used when the 0x0E104 optional header is absent)
//   export table: +0x1C ImageBaseAddress (>>16 form), +0x20 Count, +0x24 Base, +0x28 ordOffset[]
static uint32_t be32(const uint8_t *p) { return *(const uint32_t *)p; } // PowerPC is big-endian: native read

static const uint32_t *find_eat(HANDLE module, uint32_t *image_base_out)
{
	const uint8_t *ldr = (const uint8_t *)(uintptr_t)module;
	const uint8_t *xex = (const uint8_t *)(uintptr_t)be32(ldr + 0x58);
	if (!MmIsAddressValid(xex) || be32(xex) != 0x58455832) { // "XEX2"
		xsdk_plugin_log("xpad: no XEX header at ldr+0x58");
		return NULL;
	}
	const uint32_t image_base = be32(ldr + 0x1C);
	const uint32_t image_size = be32(ldr + 0x20);
	uint32_t eat_addr = 0;
	const uint32_t n = be32(xex + 0x14);
	for (uint32_t i = 0; i < n && i < 64; ++i) {
		if (be32(xex + 0x18 + i * 8) == 0x0000E104) { // a PE export directory instead; not handled
			xsdk_plugin_log("xpad: xam has a 0xE104 export header, which this plugin does not parse");
			return NULL;
		}
	}
	// In a loaded module the header's security-info field is already an absolute address (DashLaunch reads it as a
	// pointer); on disk it is an offset. Accept both.
	const uint32_t sec_field = be32(xex + 0x10);
	const uint8_t *sec = (sec_field >= (uint32_t)(uintptr_t)xex) ? (const uint8_t *)(uintptr_t)sec_field : xex + sec_field;
	if (!MmIsAddressValid(sec + 0x15C)) {
		xsdk_plugin_log("xpad: security info %08x is not mapped", (unsigned)(uintptr_t)sec);
		return NULL;
	}
	// ExportTableAddress is the word in the image-info block that points inside the module's own image. Observed at
	// +0x160 on this console's xam.xex (not +0x15C as in some references); take whichever candidate qualifies.
	static const uint32_t candidates[] = { 0x160, 0x15C, 0x164 };
	for (unsigned c = 0; c < sizeof(candidates) / sizeof(candidates[0]); ++c) {
		const uint32_t v = be32(sec + candidates[c]);
		if (v >= image_base && v < image_base + image_size && (v & 3) == 0) {
			eat_addr = v;
			xsdk_plugin_log("xpad: export table candidate at sec+%x = %08x", (unsigned)candidates[c], (unsigned)v);
			break;
		}
	}
	xsdk_plugin_log("xpad: ldr=%08x xex=%08x sec=%08x eat=%08x image=%08x size=%08x", (unsigned)(uintptr_t)ldr, (unsigned)(uintptr_t)xex, (unsigned)(uintptr_t)sec, (unsigned)eat_addr, (unsigned)image_base, (unsigned)image_size);
	xsdk_plugin_log("xpad: eat valid=%d prot=%08x; sec+0x108..0x160 words follow", (int)MmIsAddressValid((const void *)(uintptr_t)eat_addr), (unsigned)MmQueryAddressProtect(eat_addr));
	for (uint32_t o = 0x108; o < 0x160; o += 16)
		xsdk_plugin_log("xpad: sec+%03x: %08x %08x %08x %08x", (unsigned)o, (unsigned)be32(sec + o), (unsigned)be32(sec + o + 4), (unsigned)be32(sec + o + 8), (unsigned)be32(sec + o + 12));
	const uint32_t *eat = (const uint32_t *)(uintptr_t)eat_addr;
	if (!MmIsAddressValid(eat)) {
		xsdk_plugin_log("xpad: export table %08x is not mapped", (unsigned)eat_addr);
		return NULL;
	}
	xsdk_plugin_log("xpad: eat words: %08x %08x %08x %08x %08x %08x %08x %08x %08x %08x", (unsigned)eat[0], (unsigned)eat[1], (unsigned)eat[2], (unsigned)eat[3], (unsigned)eat[4], (unsigned)eat[5], (unsigned)eat[6], (unsigned)eat[7], (unsigned)eat[8], (unsigned)eat[9]);
	if ((eat[8] << 16) != image_base) {
		xsdk_plugin_log("xpad: export table base %08x != module base %08x; layout assumption wrong", (unsigned)(eat[8] << 16), (unsigned)image_base);
		return NULL;
	}
	(void)image_size;
	if (image_size && eat[9] < XAM_INPUT_GET_STATE_ORDINAL) {
		xsdk_plugin_log("xpad: export table too small (%u)", (unsigned)eat[9]);
		return NULL;
	}
	if (image_base_out)
		*image_base_out = image_base;
	return eat;
}

#if XPAD_INLINE
// ---- in-place hook ------------------------------------------------------------------------------------------------
// XamInputGetState's first four instructions on this console (kernel 17559, read from the log) are
//     mflr r12 ; bl <save-registers helper> ; stwu r1,-N(r1) ; li r30,0
// They are replaced by   lis r11,hi ; ori r11,r11,lo ; mtctr r11 ; bctr   -> hooked_get_state.
// The trampoline runs the four originals (the bl re-done as an absolute call, since it is PC-relative) and jumps to the
// fifth instruction. The patch is only applied if the four words match exactly; anything else falls back to the table hook.
__asm__(".section .text.xpad_tramp,\"ax\",@progbits\n"
	".balign 16\n"
	".globl xpad_tramp\n"
	"xpad_tramp:\n"
	".rept 12\n nop\n .endr\n"
	".previous\n");
__asm__(".section .text.xpad_tramp2,\"ax\",@progbits\n"
	".balign 16\n"
	".globl xpad_tramp2\n"
	"xpad_tramp2:\n"
	".rept 12\n nop\n .endr\n"
	".previous\n");
extern uint32_t xpad_tramp[12];
extern uint32_t xpad_tramp2[12];
__asm__(".section .text.xpad_tramp3,\"ax\",@progbits\n"
	".balign 16\n"
	".globl xpad_tramp3\n"
	"xpad_tramp3:\n"
	".rept 12\n nop\n .endr\n"
	".previous\n");
extern uint32_t xpad_tramp3[12];
__asm__(".section .text.xpad_tramp4,\"ax\",@progbits\n"
	".balign 16\n"
	".globl xpad_tramp4\n"
	"xpad_tramp4:\n"
	".rept 12\n nop\n .endr\n"
	".previous\n");
extern uint32_t xpad_tramp4[12];
__asm__(".section .text.xpad_tramp5,\"ax\",@progbits\n"
	".balign 16\n"
	".globl xpad_tramp5\n"
	"xpad_tramp5:\n"
	".rept 12\n nop\n .endr\n"
	".previous\n");
extern uint32_t xpad_tramp5[12];
__asm__(".section .text.xpad_tramp6,\"ax\",@progbits\n"
	".balign 16\n"
	".globl xpad_tramp6\n"
	"xpad_tramp6:\n"
	".rept 12\n nop\n .endr\n"
	".previous\n");
extern uint32_t xpad_tramp6[12];
__asm__(".section .text.xpad_tramp7,\"ax\",@progbits\n"
	".balign 16\n"
	".globl xpad_tramp7\n"
	"xpad_tramp7:\n"
	".rept 12\n nop\n .endr\n"
	".previous\n");
extern uint32_t xpad_tramp7[12];


static void flush_word(volatile uint32_t *p)
{
	__asm__ volatile("dcbst 0,%0 ; sync ; icbi 0,%0 ; sync ; isync" : : "r"(p) : "memory");
}

static uint32_t lis_r11(uint32_t v) { return 0x3D600000u | (v >> 16); }
static uint32_t ori_r11(uint32_t v) { return 0x616B0000u | (v & 0xFFFF); }

static bool install_inline_to(void *expected, uint32_t *xpad_tramp, void *hook_fn, void **real_out, bool any_w3)
{
	volatile uint32_t *f = (volatile uint32_t *)expected;
	if (!MmIsAddressValid((const void *)f) || !MmIsAddressValid((const void *)(f + 4)))
		return false;
	const uint32_t w0 = f[0], w1 = f[1], w2 = f[2], w3 = f[3];
	xsdk_plugin_log("xpad: inline: prologue %08x %08x %08x %08x", (unsigned)w0, (unsigned)w1, (unsigned)w2, (unsigned)w3);
	const bool pat_a = w0 == 0x7D8802A6u /* mflr r12 */ && (w1 >> 26) == 18 && (w1 & 3) == 1 /* bl, relative */ &&
		(w2 & 0xFFFF0000u) == 0x94210000u /* stwu r1,d(r1) */ &&
		(any_w3 ? !((w3 >> 26) >= 16 && (w3 >> 26) <= 19) /* not a branch */ : w3 == 0x3BC00000u /* li r30,0 */);
	// pattern B: four instructions with nothing PC-relative in them (no branch opcode), so they can be copied as they are
	const bool pat_b = any_w3 && w0 == 0x7D8802A6u && (w2 & 0xFFFF0000u) == 0x94210000u && !((w1 >> 26) >= 16 && (w1 >> 26) <= 19) &&
		!((w3 >> 26) >= 16 && (w3 >> 26) <= 19);
	if (!pat_a && !pat_b) {
		xsdk_plugin_log("xpad: inline: prologue is not the expected one; not patching");
		return false;
	}
	const uint32_t fa = (uint32_t)(uintptr_t)f;
	const int32_t li = pat_a ? (int32_t)((w1 & 0x03FFFFFCu) << 6) >> 6 : 0;
	const uint32_t bl_target = fa + 4 + (uint32_t)li;
	const uint32_t cont = fa + 16;
	const uint32_t hook = (uint32_t)(uintptr_t)hook_fn;

	// 1. the trampoline
	const uint32_t t_a[11] = {
		0x7D8802A6u,                         // mflr r12
		lis_r11(bl_target), ori_r11(bl_target), 0x7D6903A6u, 0x4E800421u, // lis/ori r11 ; mtctr r11 ; bctrl
		w2, w3,                              // stwu ; the fourth original
		lis_r11(cont), ori_r11(cont), 0x7D6903A6u, 0x4E800420u,           // lis/ori r11 ; mtctr r11 ; bctr
	};
	const uint32_t t_b[8] = {
		w0, w1, w2, w3,
		lis_r11(cont), ori_r11(cont), 0x7D6903A6u, 0x4E800420u,
	};
	const uint32_t *t = pat_a ? t_a : t_b;
	const int tn = pat_a ? 11 : 8;
	const uint32_t tp = MmQueryAddressProtect((uint32_t)(uintptr_t)xpad_tramp);
	MmSetAddressProtect((void *)xpad_tramp, 48, 0x40 /* PAGE_EXECUTE_READWRITE */);
	for (int i = 0; i < tn; ++i) {
		xpad_tramp[i] = t[i];
		flush_word(&xpad_tramp[i]);
	}
	if (tp)
		MmSetAddressProtect((void *)xpad_tramp, 48, tp);
	*real_out = (void *)xpad_tramp;
	xsdk_plugin_log("xpad: inline: trampoline at %08x (bl target %08x, continue %08x)", (unsigned)(uintptr_t)xpad_tramp, (unsigned)bl_target, (unsigned)cont);

	// 2. the patch
	const uint32_t fp = MmQueryAddressProtect(fa);
	MmSetAddressProtect((void *)f, 16, 0x40);
	f[0] = lis_r11(hook);
	f[1] = ori_r11(hook);
	f[2] = 0x7D6903A6u;
	f[3] = 0x4E800420u;
	for (int i = 0; i < 4; ++i)
		flush_word(&f[i]);
	if (fp)
		MmSetAddressProtect((void *)f, 16, fp);
	xsdk_plugin_log("xpad: inline: patched %08x -> %08x (now %08x %08x %08x %08x)", (unsigned)fa, (unsigned)hook, (unsigned)f[0], (unsigned)f[1], (unsigned)f[2], (unsigned)f[3]);
	return true;
}
static bool install_inline(void *expected)
{
	void *real = NULL;
	if (!install_inline_to(expected, xpad_tramp, (void *)hooked_get_state, &real, false))
		return false;
	real_get_state = (XamInputGetStateFn)(uintptr_t)real;
	return true;
}

#endif

#if XPAD_INLINE
// XamInputGetCapabilities (xam ordinal 400): (user, flags, X_INPUT_CAPABILITIES *), 20 bytes -- the prologue clears 0x14
// bytes at the third argument. Layout from xenia xam_input.cc: type u8, sub_type u8, flags u16, gamepad (12 bytes), vibration
// (4 bytes). Titles that find no pad here do not poll for one, so a live phone slot is reported as a connected gamepad.
typedef uint32_t (*XamInputGetCapsFn)(uint32_t, uint32_t, uint8_t *);
static XamInputGetCapsFn real_get_caps;
static volatile uint32_t caps_calls, caps_faked, cdiag_n, cdiag_logged, cdiag[32][6];

static uint32_t hooked_get_caps(uint32_t user, uint32_t flags, uint8_t *caps)
{
	uint32_t rc = real_get_caps(user, flags, caps);
	++caps_calls;
	if (cdiag_n < 32) { // record what the console says, for the listener to log
		cdiag[cdiag_n][0] = user; cdiag[cdiag_n][1] = flags; cdiag[cdiag_n][2] = rc;
		cdiag[cdiag_n][3] = caps ? *(volatile uint32_t *)caps : 0; // type, subtype, flags
		cdiag[cdiag_n][4] = caps ? *(volatile uint32_t *)(caps + 4) : 0; // buttons, triggers
		cdiag[cdiag_n][5] = (uint32_t)(uintptr_t)__builtin_return_address(0);
		cdiag_n = cdiag_n + 1;
	}
	if (rc == ERROR_SUCCESS_ || caps == NULL)
		return rc;
	uint32_t u = user;
	uint64_t now;
	KeQuerySystemTime(&now);
	if (u == 0xFF) { // "any pad"
		u = 4;
		for (uint32_t i = 0; i < 4; ++i)
			if (slots[i].active && now - slots[i].last < 10000000ull) { u = i; break; }
	}
	if (u > 3 || !slots[u].active || now - slots[u].last >= 10000000ull) // phone idle for over 1 s: really not there
		return rc;
	memset(caps, 0, 20);
	caps[0] = 1; // XINPUT_DEVTYPE_GAMEPAD
	caps[1] = 1; // XINPUT_DEVSUBTYPE_GAMEPAD
	*(uint16_t *)(caps + 4) = 0xF7FF; // what a real pad reports (captured from the console)
	caps[6] = 0xFF; caps[7] = 0xFF; // triggers
	*(uint16_t *)(caps + 8) = 0xFFC0; *(uint16_t *)(caps + 10) = 0xFFC0; // sticks, as XInput reports them
	*(uint16_t *)(caps + 12) = 0xFFC0; *(uint16_t *)(caps + 14) = 0xFFC0;
	++caps_faked;
	return ERROR_SUCCESS_;
}

// ---- keystrokes -------------------------------------------------------------------------------------------------
// Aurora and the dashboard navigate with XamInputGetKeystroke / ...Ex, which ask xam's own table of connected pads first and
// answer "not connected" without ever calling GetState or GetCapabilities. With no real pad those never see the phone, so
// when the real call says "not connected" the phone's state is turned into key events here, the way a pad would produce them.
// X_INPUT_KEYSTROKE (xenia): virtual_key u16, unicode u16, flags u16, user_index u8, hid_code u8. ERROR_EMPTY = 4306.
enum { VK_FLAG_DOWN = 1, VK_FLAG_UP = 2, VK_FLAG_REPEAT = 4, ERROR_EMPTY_ = 4306, NKEYS = 24 };
static const uint16_t ks_vk[NKEYS] = {
	0x5800, 0x5801, 0x5802, 0x5803, 0x5804, 0x5805, 0x5806, 0x5807, // A B X Y RB LB LT RT
	0x5810, 0x5811, 0x5812, 0x5813, 0x5814, 0x5815, 0x5816, 0x5817, // dpad up/down/left/right, start, back, L3, R3
	0x5820, 0x5821, 0x5822, 0x5823, 0x5830, 0x5831, 0x5832, 0x5833, // left stick up/down/right/left, right stick up/down/right/left
};
// Each thread that reads keystrokes is its own consumer with its own idea of which keys it has already been told about; if
// they shared one, whoever polled first (Aurora, 500 times a second) would swallow every event. A consumer first seen while a
// system UI is up is the Guide's; otherwise it is a title or the dashboard.
typedef struct { volatile uint32_t thread, is_title, down; volatile uint64_t repeat, last_call; } KsConsumer;
static KsConsumer ks_cons[8];
static volatile uint32_t ks_ui_deliveries; // events given to the Guide's consumer while a system UI was up
static volatile uint32_t ks_synth, ks_calls, ks_log_n, ks_log[24][4];

static KsConsumer *ks_consumer(void)
{
	uint32_t region;
	__asm__ volatile("mr %0, 13" : "=r"(region));
	const uint32_t thread = *(volatile uint32_t *)(uintptr_t)(region + 0x100);
	for (int i = 0; i < 8; ++i) {
		if (ks_cons[i].thread == thread) return &ks_cons[i];
		if (ks_cons[i].thread == 0) {
			ks_cons[i].is_title = XamIsUIActive() == 0; // first sight while a system UI is up: that is the Guide's reader
			ks_cons[i].down = 0;
			ks_cons[i].thread = thread;
			return &ks_cons[i];
		}
	}
	return &ks_cons[7]; // table full: share the last
}

static bool thread_reads_keystrokes(uint32_t thread, uint64_t now)
{
	for (int i = 0; i < 8; ++i)
		if (ks_cons[i].thread == thread)
			return ks_cons[i].last_call != 0 && now - ks_cons[i].last_call < 10000000ull; // asked for keystrokes within 1 s
	return false;
}

static uint32_t ks_mask(const Slot *p)
{
	uint32_t b = p->buttons, m = 0;
	if (b & 0x1000) m |= 1u << 0;  // A
	if (b & 0x2000) m |= 1u << 1;  // B
	if (b & 0x4000) m |= 1u << 2;  // X
	if (b & 0x8000) m |= 1u << 3;  // Y
	if (b & 0x0200) m |= 1u << 4;  // RB
	if (b & 0x0100) m |= 1u << 5;  // LB
	if (p->lt > 100) m |= 1u << 6;
	if (p->rt > 100) m |= 1u << 7;
	if (b & 0x0001) m |= 1u << 8;  // dpad up
	if (b & 0x0002) m |= 1u << 9;
	if (b & 0x0004) m |= 1u << 10;
	if (b & 0x0008) m |= 1u << 11;
	if (b & 0x0010) m |= 1u << 12; // start
	if (b & 0x0020) m |= 1u << 13; // back
	if (b & 0x0040) m |= 1u << 14;
	if (b & 0x0080) m |= 1u << 15;
	if (p->ly > 16000) m |= 1u << 16;   // left stick up    (VK_PAD_LTHUMB_UP 0x5820)
	if (p->ly < -16000) m |= 1u << 17;  // down 0x5821
	if (p->lx > 16000) m |= 1u << 18;   // right 0x5822
	if (p->lx < -16000) m |= 1u << 19;  // left 0x5823
	if (p->ry > 16000) m |= 1u << 20;   // right stick up   (VK_PAD_RTHUMB_UP 0x5830)
	if (p->ry < -16000) m |= 1u << 21;  // down 0x5831
	if (p->rx > 16000) m |= 1u << 22;   // right 0x5832
	if (p->rx < -16000) m |= 1u << 23;  // left 0x5833
	return m;
}

// Fills *ks and returns 0 if the phone has a new key event for user u; returns ERROR_EMPTY_ if the phone is the pad but nothing
// changed; returns rc_real if the phone is not a live pad.
static uint32_t synth_keystroke(uint32_t u, uint8_t *ks, uint32_t rc_real)
{
	if (u > 3 || ks == NULL || !slots[u].active)
		return rc_real;
	uint64_t now;
	KeQuerySystemTime(&now);
	if (now - slots[u].last >= 10000000ull) // silent for over a second: not there
		return rc_real;
	KsConsumer *c = ks_consumer();
	c->last_call = now;
	uint32_t cur = (now - slots[u].last > NEUTRAL_AFTER_100NS) ? 0 : ks_mask(&slots[u]);
	// While a system UI is up, only the Guide's reader gets the phone's input, and the Guide closes on a B press that no title
	// ever sees (a real pad's input goes to the Guide alone in the same way).
	const bool pulsing = pulse_until[u] && now < pulse_until[u];
	if (pulsing || c->is_title == 0 || c->down || (cur ^ c->down)) {
		const bool ui = XamIsUIActive() != 0;
		if (ui && c->is_title) {
			c->down = cur; // already-held keys are not news when the UI closes
			return ERROR_EMPTY_;
		}
		if (!ui && !c->is_title) {
			c->down = cur;
			return ERROR_EMPTY_;
		}
		if (ui && !c->is_title && pulsing)
			cur |= 1u << 1; // B
	}
	const uint32_t rep = c->down;
	const uint32_t diff = cur ^ rep;
	uint32_t key = 0, flags = 0;
	if (diff) {
		for (uint32_t i = 0; i < NKEYS; ++i) {
			if (diff & (1u << i)) {
				key = i;
				if (cur & (1u << i)) { flags = VK_FLAG_DOWN; c->down = rep | (1u << i); c->repeat = now + 4000000ull; } // repeat after 400 ms
				else { flags = VK_FLAG_UP; c->down = rep & ~(1u << i); }
				break;
			}
		}
	} else if (rep & 0xFFFF00u /* directions */ && now >= c->repeat) {
		for (uint32_t i = 8; i < NKEYS; ++i)
			if ((rep & (1u << i)) && (i < 12 || i >= 16)) { key = i; flags = VK_FLAG_DOWN | VK_FLAG_REPEAT; c->repeat = now + 1000000ull; break; } // then every 100 ms
	}
	if (!flags)
		return ERROR_EMPTY_;
	*(uint16_t *)(ks + 0) = ks_vk[key];
	*(uint16_t *)(ks + 2) = 0;
	*(uint16_t *)(ks + 4) = (uint16_t)flags;
	ks[6] = (uint8_t)u;
	ks[7] = 0;
	++ks_synth;
	trace_add(2, ks_vk[key], flags, c->thread);
	if (!c->is_title)
		++ks_ui_deliveries;
	return 0;
}

static uint32_t first_live_slot(void)
{
	uint64_t now;
	KeQuerySystemTime(&now);
	for (uint32_t i = 0; i < 4; ++i)
		if (slots[i].active && now - slots[i].last < 10000000ull) return i;
	return 4;
}

typedef uint32_t (*Ks3Fn)(uint32_t, uint32_t, uint8_t *);
static Ks3Fn real_ks, real_ks_ex, real_ks_hud, real_ks_hud2;

static void ks_note(uint32_t which, uint32_t a, uint32_t flags, uint32_t rc)
{
	++ks_calls;
	if (ks_log_n < 24) {
		ks_log[ks_log_n][0] = which; ks_log[ks_log_n][1] = a; ks_log[ks_log_n][2] = flags; ks_log[ks_log_n][3] = rc;
		ks_log_n = ks_log_n + 1;
	}
}

// 403: (user, flags, keystroke*)
static uint32_t hooked_ks(uint32_t user, uint32_t flags, uint8_t *ks)
{
	uint32_t rc = real_ks(user, flags, ks);
	ks_note(403, user, flags, rc);
	if (rc != 0x48F && rc != ERROR_EMPTY_) // not connected, or connected with nothing new (xam took the phone for a pad)
		return rc;
	uint32_t u = user == 0xFF ? first_live_slot() : user;
	return synth_keystroke(u, ks, rc);
}

// 408: (uint32_t *user, flags, keystroke*); the user index is read, and for 0xFF written back
static uint32_t hooked_ks_ex(uint32_t *user, uint32_t flags, uint8_t *ks)
{
	const uint32_t want = user ? *user : 0xFF;
	uint32_t rc = real_ks_ex((uint32_t)(uintptr_t)user, flags, ks);
	ks_note(408, want, flags, rc);
	if ((rc != 0x48F && rc != ERROR_EMPTY_) || user == NULL)
		return rc;
	uint32_t u = want == 0xFF ? first_live_slot() : want;
	rc = synth_keystroke(u, ks, rc);
	if (rc == 0 && want == 0xFF)
		*user = u;
	return rc;
}

// 409 and 413 are only observed for now (pass-through), to learn whether the Guide uses them.
static uint32_t hooked_ks_hud(uint32_t a, uint32_t b, uint8_t *c) { uint32_t rc = real_ks_hud(a, b, c); ks_note(409, a, b, rc); return rc; }
static uint32_t hooked_ks_hud2(uint32_t a, uint32_t b, uint8_t *c) { uint32_t rc = real_ks_hud2(a, b, c); ks_note(413, a, b, rc); return rc; }

static void install_ks_hooks(void)
{
	HANDLE xam = 0;
	if (XexGetModuleHandle("xam.xex", &xam) != 0 || !xam)
		return;
	struct { uint32_t ord; uint32_t *tramp; void *hook; Ks3Fn *real; } t[4] = {
		{ 403, xpad_tramp3, (void *)hooked_ks, &real_ks },
		{ 408, xpad_tramp4, (void *)hooked_ks_ex, &real_ks_ex },
		{ 409, xpad_tramp5, (void *)hooked_ks_hud, &real_ks_hud },
		{ 413, xpad_tramp6, (void *)hooked_ks_hud2, &real_ks_hud2 },
	};
	for (int i = 0; i < 4; ++i) {
		void *fn = NULL, *real = NULL;
		if (XexGetProcedureAddress(xam, t[i].ord, &fn) < 0 || !fn) {
			xsdk_plugin_log("xpad: ks: ordinal %u not resolved", (unsigned)t[i].ord);
			continue;
		}
		if (install_inline_to(fn, t[i].tramp, t[i].hook, &real, true)) {
			*t[i].real = (Ks3Fn)(uintptr_t)real;
			xsdk_plugin_log("xpad: hooked xam ordinal %u in place", (unsigned)t[i].ord);
		}
	}
}

// ---- rumble ------------------------------------------------------------------------------------------------------
// XamInputSetState (xam ordinal 402): (user, flags, const INPUT_VIBRATION *). The motors are u16 speeds.
typedef uint32_t (*XamInputSetStateFn)(uint32_t, uint32_t, const INPUT_VIBRATION *);
static XamInputSetStateFn real_set_state;

static uint32_t hooked_set_state(uint32_t user, uint32_t flags, const INPUT_VIBRATION *v)
{
	uint32_t rc = real_set_state(user, flags, v);
	if (user < 4 && v) {
		const uint16_t l = v->left_motor_speed, r = v->right_motor_speed;
		if (l != rumble_l[user] || r != rumble_r[user]) {
			rumble_l[user] = l;
			rumble_r[user] = r;
			rumble_dirty = rumble_dirty | (1u << user);
		}
		if (rc != ERROR_SUCCESS_ && slots[user].active) // the phone is that player's pad
			rc = ERROR_SUCCESS_;
	}
	return rc;
}

static void put_le16(uint8_t *p, uint16_t v) { p[0] = (uint8_t)v; p[1] = (uint8_t)(v >> 8); }

// Called from the listener loop. Sends type 4 packets: player, left speed at bytes 12-13, right at 16-17, little-endian.
static void send_rumble(int32_t s)
{
	if (!g_client_valid)
		return;
	uint64_t now;
	KeQuerySystemTime(&now);
	if (now - g_client_seen > 100000000ull) // the phone has been silent for 10 s
		return;
	for (uint32_t u = 0; u < 4; ++u) {
		const bool running = rumble_l[u] || rumble_r[u];
		const bool due = ((rumble_dirty >> u) & 1) || (running && now - rumble_sent[u] >= 2000000ull); // refresh every 200 ms
		if (!due)
			continue;
		rumble_dirty = rumble_dirty & ~(1u << u);
		rumble_sent[u] = now;
		uint8_t pkt[PACKET_BYTES];
		memset(pkt, 0, sizeof(pkt));
		pkt[0] = 'X'; pkt[1] = 'P'; pkt[2] = 'A'; pkt[3] = 'D'; pkt[4] = 1; pkt[5] = TYPE_RUMBLE; pkt[6] = (uint8_t)u;
		pkt[7] = secret[0] ? FLAG_AUTH : 0;
		const uint32_t q = ++rumble_seq;
		pkt[8] = (uint8_t)q; pkt[9] = (uint8_t)(q >> 8); pkt[10] = (uint8_t)(q >> 16); pkt[11] = (uint8_t)(q >> 24);
		put_le16(pkt + 12, rumble_l[u]);
		put_le16(pkt + 16, rumble_r[u]);
		if (secret[0]) {
			uint8_t full[32];
			hmac_sha256((const uint8_t *)secret, xp_strlen(secret), pkt, TAG_OFFSET, full);
			memcpy(pkt + TAG_OFFSET, full, TAG_BYTES);
		}
		NetDll_sendto(g_caller, s, pkt, sizeof(pkt), 0, g_client_raw, sizeof(g_client_raw));
	}
}

static void install_rumble_hook(void)
{
	HANDLE xam = 0;
	void *fn = NULL, *real = NULL;
	if (XexGetModuleHandle("xam.xex", &xam) != 0 || !xam || XexGetProcedureAddress(xam, 402, &fn) < 0 || !fn) {
		xsdk_plugin_log("xpad: rumble: ordinal 402 not resolved");
		return;
	}
	if (install_inline_to(fn, xpad_tramp7, (void *)hooked_set_state, &real, true)) {
		real_set_state = (XamInputSetStateFn)(uintptr_t)real;
		xsdk_plugin_log("xpad: hooked XamInputSetState in place (rumble)");
	}
}

static bool install_caps_hook(void)
{
	HANDLE xam = 0;
	void *fn = NULL;
	if (XexGetModuleHandle("xam.xex", &xam) != 0 || !xam || XexGetProcedureAddress(xam, 400, &fn) < 0 || !fn) {
		xsdk_plugin_log("xpad: caps: ordinal 400 not resolved");
		return false;
	}
	void *real = NULL;
	if (!install_inline_to(fn, xpad_tramp2, (void *)hooked_get_caps, &real, true))
		return false;
	real_get_caps = (XamInputGetCapsFn)(uintptr_t)real;
	xsdk_plugin_log("xpad: hooked XamInputGetCapabilities in place");
	return true;
}

#endif

static bool install_hook(void)
{
	HANDLE xam = 0;
	if (XexGetModuleHandle("xam.xex", &xam) != 0 || !xam) {
		xsdk_plugin_log("xpad: xam.xex is not loaded");
		return false;
	}
	void *expected = NULL;
	if (XexGetProcedureAddress(xam, XAM_INPUT_GET_STATE_ORDINAL, &expected) < 0 || !expected) {
		xsdk_plugin_log("xpad: cannot resolve xam ordinal 401");
		return false;
	}
#if XPAD_INLINE
	if (install_inline(expected)) {
		xsdk_plugin_log("xpad: hooked XamInputGetState in place");
		return true;
	}
#endif
	uint32_t base = 0;
	const uint32_t *eat = find_eat(xam, &base);
	if (!eat)
		return false;
	if (eat[10] > 1) {
		xsdk_plugin_log("xpad: export base %u is not 0 or 1; refusing", (unsigned)eat[10]);
		return false;
	}
	volatile uint32_t *slot = (volatile uint32_t *)&eat[11 + (XAM_INPUT_GET_STATE_ORDINAL - eat[10])];
	if (!MmIsAddressValid((const void *)slot)) {
		xsdk_plugin_log("xpad: export slot %08x is not mapped", (unsigned)(uintptr_t)slot);
		return false;
	}
	// The proof: the table's entry must point at exactly what the kernel says ordinal 401 is.
	if ((uint32_t)(base + *slot) != (uint32_t)(uintptr_t)expected) {
		xsdk_plugin_log("xpad: export entry %08x != resolved %08x; refusing to patch", (unsigned)(base + *slot), (unsigned)(uintptr_t)expected);
		return false;
	}
	{ // diagnostics only: the function's first instructions, to see whether it can be patched in place
		const uint32_t *code = (const uint32_t *)expected;
		xsdk_plugin_log("xpad: fn %08x prot=%08x valid=%d", (unsigned)(uintptr_t)expected, (unsigned)MmQueryAddressProtect((uint32_t)(uintptr_t)expected), (int)MmIsAddressValid(code));
		if (MmIsAddressValid(code) && MmIsAddressValid(code + 7))
			xsdk_plugin_log("xpad: fn code: %08x %08x %08x %08x %08x %08x %08x %08x", (unsigned)code[0], (unsigned)code[1], (unsigned)code[2], (unsigned)code[3], (unsigned)code[4], (unsigned)code[5], (unsigned)code[6], (unsigned)code[7]);
	}
	real_get_state = (XamInputGetStateFn)expected;
	MmSetAddressProtect((void *)slot, 4, 0x04 /* PAGE_READWRITE */);
	*slot = (uint32_t)(uintptr_t)hooked_get_state - base;
	__asm__ volatile("dcbst 0,%0 ; sync ; icbi 0,%0 ; isync" : : "r"(slot) : "memory");
	xsdk_plugin_log("xpad: slot now %08x (ours=%08x)", (unsigned)*slot, (unsigned)((uint32_t)(uintptr_t)hooked_get_state - base));
	xsdk_plugin_log("xpad: hooked XamInputGetState (%08x -> %08x)", (unsigned)(uintptr_t)expected, (unsigned)(uintptr_t)hooked_get_state);
	return true;
}

// While the Guide is open something polls XamInputGetState ~6000 times a second and starves this thread at its default
// priority (the log showed ~10 packets in 5 s instead of ~250). Raise our base priority; the thread sleeps almost all the
// time, so it costs nothing. The current thread comes from the processor control region (r13 + 0x100), as xsdk's own
// xsdk_thread_move does (xsdk src/thread.c).
static void raise_priority(void)
{
	uint32_t region;
	__asm__ volatile("mr %0, 13" : "=r"(region));
	void *const self = (void *)(uintptr_t)*(volatile uint32_t *)(uintptr_t)(region + 0x100);
	if (!self || !MmIsAddressValid(self)) {
		xsdk_plugin_log("xpad: no current thread object; priority unchanged");
		return;
	}
	const int32_t before = KeQueryBasePriorityThread(self);
	KeSetBasePriorityThread(self, XPAD_PRIORITY);
	xsdk_plugin_log("xpad: thread priority %d -> %d (asked %d)", (int)before, (int)KeQueryBasePriorityThread(self), (int)XPAD_PRIORITY);
}

void plugin_main(HANDLE module)
{
	(void)module;
	xsdk_plugin_log_open(XPAD_LOG_PATH);
	xsdk_plugin_log("xpad: starting, port %d, %s", XPAD_PORT, secret[0] ? "authenticated" : "UNAUTHENTICATED");

	sleep_ms(XPAD_START_DELAY_MS);
#if XPAD_PRIORITY != 0
	raise_priority();
#endif
	int32_t s = -1;
	while (s < 0) { // the network may come up after the plugin loads
		s = open_socket();
		if (s < 0)
			sleep_ms(2000);
	}
	xsdk_plugin_log("xpad: listening (network caller %u)", (unsigned)g_caller);
#if XPAD_HOOK
	// Only now, well after boot: probing xam's tables earlier read unsettled memory and froze the console.
	if (!install_hook())
		xsdk_plugin_log("xpad: hook not installed; the listener still runs but input will not reach titles");
#if XPAD_INLINE
	else {
		install_caps_hook();
		install_ks_hooks();
		install_rumble_hook();
	}
#endif
#else
	xsdk_plugin_log("xpad: built without the hook (XPAD_HOOK=0); listener only");
#endif
	{ // read-only survey of the other input exports: where they are and how they start (to decide what can be hooked)
		static const uint32_t ords[] = { 400, 402, 403, 408, 409, 413 };
		HANDLE xam = 0;
		if (XexGetModuleHandle("xam.xex", &xam) == 0 && xam) {
			for (int i = 0; i < 6; ++i) {
				void *fn = NULL;
				if (XexGetProcedureAddress(xam, ords[i], &fn) < 0 || !fn || !MmIsAddressValid(fn) || !MmIsAddressValid((const char *)fn + 32)) {
					xsdk_plugin_log("xpad: survey ord %u: unresolved", (unsigned)ords[i]);
					continue;
				}
				const volatile uint32_t *w = (const volatile uint32_t *)fn;
				xsdk_plugin_log("xpad: survey ord %u @%08x: %08x %08x %08x %08x %08x %08x %08x %08x", (unsigned)ords[i], (unsigned)(uintptr_t)fn,
					(unsigned)w[0], (unsigned)w[1], (unsigned)w[2], (unsigned)w[3], (unsigned)w[4], (unsigned)w[5], (unsigned)w[6], (unsigned)w[7]);
			}
		}
	}
	// Capture aid: every notification the system sends (area mask all), so what a real pad being plugged in triggers is visible.
#if XPAD_NOTIFY_LOG
	HANDLE nlistener = XamNotifyCreateListener(UINT64_MAX, 10);
#else
	HANDLE nlistener = 0;
#endif
	uint32_t nlogged = 0;
	xsdk_plugin_log("xpad: notification listener %s", nlistener ? "open" : "off");
	uint32_t logged = 0, reports = 0, last_sig = 0;
	uint64_t last_report = 0;
	uint64_t started_at;
	KeQuerySystemTime(&started_at);
	uint32_t reopen_checks = 0;
	for (;;) {
		uint8_t buf[64];
		SockAddrIn from;
		int32_t from_len = sizeof(from);
		const int32_t n = NetDll_recvfrom(g_caller, s, buf, sizeof(buf), 0, &from, &from_len);
		if (n > 0 && logged < 20) {
			xsdk_plugin_log("xpad: rx %d bytes from %08x:%u type=%d", (int)n, (unsigned)from.addr, (unsigned)from.port, (int)buf[5]);
			++logged;
		}
		if (n == PACKET_BYTES)
			ever_rx = 1;
		if (n == PACKET_BYTES)
			handle_packet(s, buf, &from);
		else
			sleep_ms(5);
		send_rumble(s);
		// A socket opened before the console's network finished starting can bind and still never receive. If nothing has
		// ever arrived, open a fresh one at 30 s and 60 s after start (once each, never while packets flow).
		if (!ever_rx && reopen_checks < 2) {
			uint64_t t2;
			KeQuerySystemTime(&t2);
			if (t2 - started_at > (uint64_t)300000000 * (reopen_checks + 1)) {
				++reopen_checks;
				NetDll_closesocket(g_caller, s);
				int32_t fresh = open_socket();
				while (fresh < 0) {
					sleep_ms(2000);
					fresh = open_socket();
				}
				s = fresh;
				xsdk_plugin_log("xpad: nothing received yet, socket reopened (%u)", (unsigned)reopen_checks);
			}
		}
		{
			uint32_t nid = 0, nparam = 0;
			while (nlistener && nlogged < 120 && XNotifyGetNext(nlistener, 0, &nid, &nparam)) {
				++nlogged;
				xsdk_plugin_log("xpad: notification id=%08x param=%08x", (unsigned)nid, (unsigned)nparam);
			}
#ifdef XPAD_TRACE
			static uint32_t trace_logged;
			while (trace_logged < trace_n && trace_logged < TRACE_MAX) {
				const uint32_t i = trace_logged++;
				if (trace_ev[i][0] == 1)
					xsdk_plugin_log("xpad: trace t=%u pkt-change btn/trg=%08x lx/ly=%08x seq=%u", (unsigned)trace_ev[i][1], (unsigned)trace_ev[i][2], (unsigned)trace_ev[i][3], (unsigned)trace_ev[i][4]);
				else if (trace_ev[i][0] == 3)
					xsdk_plugin_log("xpad: trace t=%u pad-resumed seq=%u", (unsigned)trace_ev[i][1], (unsigned)trace_ev[i][4]);
				else
					xsdk_plugin_log("xpad: trace t=%u keystroke vk=%04x flags=%u thread=%08x", (unsigned)trace_ev[i][1], (unsigned)trace_ev[i][2], (unsigned)trace_ev[i][3], (unsigned)trace_ev[i][4]);
			}
#endif
			static uint32_t ks_logged;
			while (ks_logged < ks_log_n && ks_logged < 24) {
				const uint32_t i = ks_logged++;
				xsdk_plugin_log("xpad: keystroke-call ord=%u user=%u flags=%08x rc=%08x", (unsigned)ks_log[i][0], (unsigned)ks_log[i][1], (unsigned)ks_log[i][2], (unsigned)ks_log[i][3]);
			}
			while (cdiag_logged < cdiag_n && cdiag_logged < 32) {
				const uint32_t i = cdiag_logged++;
				xsdk_plugin_log("xpad: caps-call user=%u flags=%08x rc=%08x out=%08x %08x caller=%08x", (unsigned)cdiag[i][0], (unsigned)cdiag[i][1], (unsigned)cdiag[i][2], (unsigned)cdiag[i][3], (unsigned)cdiag[i][4], (unsigned)cdiag[i][5]);
			}
		}
		while (diag_logged < diag_n && diag_logged < 24) { // polls that came back "no pad" or with an odd user index
			const uint32_t i = diag_logged++;
			xsdk_plugin_log("xpad: nopad-poll user=%u flags=%08x rc=%08x caller=%08x", (unsigned)diag_user[i], (unsigned)diag_flags[i], (unsigned)diag_rc[i], (unsigned)diag_caller[i]);
		}
		if (pulse_caller_log) {
			xsdk_plugin_log("xpad: guide pulse delivered to caller %08x", (unsigned)pulse_caller_log);
			pulse_caller_log = 0;
		}
		uint64_t now;
		KeQuerySystemTime(&now);
		if (now - last_report > (uint64_t)50000000 && reports < 80) { // every 5 s, only when something changed
			last_report = now;
			const uint32_t sig = hook_calls[0] + hook_calls[1] + hook_calls[2] + hook_calls[3] + state_pkts[0] + hook_injected[0];
			if (sig != last_sig) {
				last_sig = sig;
				++reports;
				if (reports <= 16) {
					for (int i = 0; i < 16 && caller_addr[i]; ++i)
						if (caller_count[i] > 20)
						xsdk_plugin_log("xpad: poller thread=%08x user=%u flags=%08x calls=%u pulsed=%u", (unsigned)caller_addr[i], (unsigned)caller_user[i], (unsigned)caller_flags[i], (unsigned)caller_count[i], (unsigned)caller_pulsed[i]);
				}
				xsdk_plugin_log("xpad: wake stats changes=%u resumes=%u wake_attempts=%u wake_calls=%u", (unsigned)change_count, (unsigned)resume_count, (unsigned)wake_calls, (unsigned)wake_real);
				xsdk_plugin_log("xpad: stats guide-ks=%u ks=%u/%u caps=%u/%u any=%u hook_calls=%u,%u,%u,%u injected0=%u pkts0=%u buttons0=%04x", (unsigned)ks_ui_deliveries, (unsigned)ks_synth, (unsigned)ks_calls, (unsigned)caps_faked, (unsigned)caps_calls, (unsigned)hook_any, (unsigned)hook_calls[0], (unsigned)hook_calls[1], (unsigned)hook_calls[2], (unsigned)hook_calls[3], (unsigned)hook_injected[0], (unsigned)state_pkts[0], (unsigned)last_buttons[0]);
			}
		}
	}
}
