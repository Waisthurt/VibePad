# VibePad wire protocol — v0

Transport: one WebSocket connection from Android to the Windows Agent at `ws://<computer-ip>:8765/vibepad/`. Each message is UTF-8 JSON.

The Agent accepts one active controller. A new connection takes over after the previous session releases its inputs. The Agent signals replacement with WebSocket close code `4001` and allows 200 ms for the old connection to close. A phone receiving this code stops automatic retries until the user connects manually.

## QR connection — format v1

The Windows window generates the following QR content locally for the selected LAN IPv4 address:

```text
vibepad://connect?host=192.168.1.23&port=8765&v=1
```

Android recognizes QR codes offline, validates this exact format (private LAN IPv4, fixed port `8765`, format version `1`), fills the IP field, and uses the existing connection flow. Unrelated or unsupported codes remain on the scan screen with an explanation. Canceling or denying camera permission leaves manual connection available. The Windows QR updates when the selected address or local network changes. This is an address shortcut; device pairing is unchanged.

## Client to Agent

### Paste text

```json
{"type":"paste_text","requestId":"uuid","text":"A complete prompt, including\nnewlines."}
```

The Agent writes `text` to the Windows clipboard and injects Ctrl+V into the currently focused application.

Android waits up to five seconds for a matching successful `paste_result` before clearing the original draft. It preserves edits made while waiting. A failed, interrupted or unconfirmed upload leaves the draft available for manual retry. The phone never automatically resends text.

With Upload side-swipe enabled (the default), a gesture starting on Upload and releasing beyond its horizontal edge toward Enter, within Enter's vertical bounds, sends `paste_text` first, then sends an `ENTER` key press only after receiving a successful `paste_result` with the same `requestId`. Enter's current position determines left or right; releasing over Enter itself is not required. Releasing inside Upload only pastes, and releasing outside in other directions or above/below Enter cancels. Disabling the setting restores normal button clicks. A failed paste or disconnected session cancels the pending Enter. This uses the existing protocol and works with the 0.1.6 Agent.

### Keyboard command

```json
{"type":"key","key":"ENTER","action":"press"}
{"type":"key","key":"BACKSPACE","action":"down"}
{"type":"key","key":"BACKSPACE","action":"up"}
```

Permitted keys in v0: `ENTER`, `BACKSPACE`, `SCREENSHOT`. `press` means an atomic key down/up pair. `SCREENSHOT` invokes the standard Windows screen-snipping shortcut (`Win`+`Shift`+`S`), so it does not depend on a laptop's manufacturer-specific function-key mapping.

### Mouse controls

```json
{"type":"mouse_move","dx":12,"dy":-5}
{"type":"mouse_button","button":"left","action":"down"}
{"type":"mouse_button","button":"left","action":"up"}
{"type":"mouse_button","button":"right","action":"press"}
{"type":"mouse_scroll","delta":-120}
```

`mouse_move` is relative movement. Permitted buttons are `left` and `right`; permitted actions are `down`, `up`, and `press`. A positive wheel `delta` scrolls up.

### Clipboard shortcuts

```json
{"type":"clipboard","action":"copy"}
{"type":"clipboard","action":"paste"}
{"type":"clipboard","action":"select_all"}
{"type":"clipboard","action":"extract"}
```

`copy`, `paste`, and `select_all` inject Ctrl+C, Ctrl+V, and Ctrl+A respectively into the currently focused Windows application. `extract` does not simulate any key: it reads the current Windows text clipboard and returns it to the phone. This works consistently for text copied from browsers, WPS, and other applications.

## High-frequency mouse movement and scrolling

When the UDP receiver is available, the Agent returns `{"type":"udp_ready","port":8767,"scroll":true}` after accepting the WebSocket. Android then sends accumulated high-frequency input to UDP port `8767`. If the UDP port is busy, the WebSocket remains usable without this message.

| Input | UDP datagram |
| --- | --- |
| Mouse movement | 8 bytes, little-endian `float32 dx` followed by `float32 dy` |
| Two-finger scroll | 5 bytes, byte `0x01` followed by little-endian `int32 delta` |

Android batches both movement and scrolling at a stable 8ms cadence. The Agent accepts UDP only from the connected phone's IP address.

Android keeps emitting WebSocket fallbacks. The Agent ignores a fallback when it has received a valid UDP datagram of the corresponding kind in the last 500 ms. Movement and scrolling have independent timers. Older Agents omit `scroll:true`, so Android keeps scrolling over WebSocket only.

### Keepalive

With automatic reconnect enabled, Android checks an open connection on return to the foreground. The Agent echoes the opaque integer timestamp in a `pong`. A missing reply after 2.5 seconds triggers the normal reconnect sequence with delays of 1, 2, 5 and 10 seconds.

```json
{"type":"ping","timestamp":1783900000000}
```

## Agent to client

```json
{"type":"paste_result","requestId":"uuid","success":true,"message":"pasted"}
{"type":"clipboard_result","text":"Clipboard text","hasText":true}
{"type":"pong","timestamp":1783900000000}
{"type":"error","message":"Human-readable error"}
```

## Safety rules

- The Agent releases every held key when a socket disconnects, faults, or shuts down.
- The phone must send a `BACKSPACE` `up` event when its app enters the background.
- Commands are processed serially per connection; clipboard paste is never interleaved with another paste.
- The Agent releases held mouse buttons as well as held keyboard keys when a connection ends.
