# VibePad

VibePad turns an Android phone into a low-latency LAN input companion for a Windows computer.

Latest stable release: [VibePad 0.1.9](https://github.com/Waisthurt/VibePad/releases/tag/v0.1.9).

Version 0.1.9 keeps the camera preview proportional and crops the center to the scan window. It checks the connection on return to the foreground, restores WebSocket input if UDP stops working, and keeps unsent drafts until the computer confirms the paste. A new phone takes over control from the previous one.

## Current milestone

The repository contains a usable LAN release:

- Android phone: QR or manual IP connection, multi-line text input, clipboard extraction, customizable shortcuts, paste, Enter, hold-to-delete, and a multi-touch trackpad.
- Windows Agent: tray application, local WebSocket endpoint, UDP mouse-motion fast path, clipboard controls, and `SendInput` keyboard/mouse injection.
- Shared JSON protocol specification.

Upload side-swipe is enabled by default: hold Upload, slide out toward Enter while staying within Enter's vertical bounds, then release to paste and press Enter. The direction follows the shortcut layout. You can disable it in Settings; the help bubble explains the gesture.

Automatic discovery and device pairing are deliberately kept outside this release.

## Install on Windows

For normal use, download and run `VibePad-Agent-Setup-<version>.exe` from the release assets. The installer:

- includes the .NET runtime, so a separate .NET installation is not required;
- creates Start menu and desktop shortcuts;
- adds firewall rules for TCP `8765` and UDP `8767`, restricted to the local subnet;
- starts the Agent once after installation.

The installer requests administrator permission only to add/remove its firewall rules. In the Agent window, enable **开机自动启动** if desired.

## Run locally

### Windows Agent

Install the .NET 8 SDK, then run:

```powershell
dotnet run --project .\windows\VibePad.Agent
```

The Agent listens on TCP port `8765` and uses UDP port `8767` when available. Windows Firewall may ask for permission. Run the connection tests with `dotnet run -c Release --project .\windows\VibePad.Agent.Tests`.

### Android app

Open the `android` directory in Android Studio, allow it to install its requested SDK components, and run it on an Android device connected to the same Wi-Fi network.

Tap the **QR scan icon** to the left of Connect to scan the purple connection QR in the Windows Agent window. Both devices must be on the same LAN. Alternatively, enter the computer's LAN IP address, not `localhost`. Camera permission is only needed for scanning. The scan screen adapts to system navigation bars and keeps the scan frame near the upper third of the available area.

## Security note

VibePad has no pairing yet. Only run it on a trusted LAN; do not expose port `8765` to the Internet.
