# Wi-Fi button audit — 2.1.7

19 November 2026. Every visible handset action and both secondary actions were reviewed after the maintainer reported Netflix, Guide and Input being ignored on the small LG MT49S. A key in a firmware table does not establish that an older TV implements it. The pointer socket has no per-key acknowledgement. Tests establish mapping/wire correctness; real-TV behavior remains a maintainer check.

| Handset action | Wi-Fi route | Compatibility / hold behavior |
| --- | --- | --- |
| TV power | `POWER` | Online TV only; no network wake. |
| STB power | No verified Wi-Fi route | IR fallback with hardware; disabled without it. Requires LG Universal Remote setup. |
| 0–9 | `0`–`9` | Single digit per press. Quick Access holds need IR. |
| Dash / hold List | `DASH` / `LIST` | Explicit secondary action; firmware/tuner dependent. |
| More / hold AD/SAP | `SCREEN_REMOTE` / `AD` | Known firmware names; older firmware and broadcast/audio-description support differ. |
| Volume up/down | `VOLUMEUP` / `VOLUMEDOWN` | Repeats while held; behavior depends on audio-output configuration. |
| Mute | `MUTE` | Toggle, not explicit unmute. |
| Channel up/down | `CHANNELUP` / `CHANNELDOWN` | Repeats while held; tuner behavior, not external-box/app channel control. |
| Home | `HOME` | Single Wi-Fi press. TV long-press shortcuts need IR. |
| TV Settings | `MENU` | Known TV key, distinct from phone Settings. Firmware-dependent support. |
| D-pad | `UP`, `DOWN`, `LEFT`, `RIGHT` | Documented navigation protocol; repeats while held. |
| Wheel OK | `ENTER`, or pointer click while air mouse is active | Selected IR mode sends IR OK when not aiming. |
| Wheel scrolling | Pointer scroll while connected | Default sensitivity 0.85× retained. Offline uses IR directions if hardware exists. |
| Back | `BACK` | Single Wi-Fi press. |
| Guide | Launcher → `com.webos.app.tvguide` | Replaces ignored `GUIDE`. Requires the TV's guide app and usable tuner/EPG data. |
| Input | Launcher → `com.webos.app.inputpicker` | Replaces ignored `INPUT_HUB`. Explicit rejection can try older `com.webos.app.inputmgr` once. No fallback on permission denial, unknown/missing response, timeout or disconnect. |
| Netflix | Launcher → `netflix` | Requires available/installed app. |
| Prime Video | Launcher → `amazon` | Requires available/installed app. |
| Rakuten TV | Launcher → `ui30` | Region/app dependent. |
| Four colour buttons | `RED`, `GREEN`, `YELLOW`, `BLUE` | Context-dependent app/teletext actions. |
| Play / Pause | `PLAY` / `PAUSE` | Current media/app must handle the key. |
| Microphone | Selected dictation/offline English operation | Phone operation, not raw LG assistant audio. |
| Status gear | Opens phone Settings | Local and always available. |
| Page arrows | Remote ↔ Mouse & keyboard | Local, connected-only. |

The retained extended names exist in the extracted LG network-input key table. That is firmware-specific evidence, not universal compatibility. Documented launcher alternatives replace the reported failing actions. Currently unreported volume/channel/mute/menu/playback routes retain their repeat/toggle behavior. Service/factory keys are excluded. The pure Java test checks coverage of all 38 visible keys and two secondary actions; native mock checks verify actual frames, but cannot establish that a physical TV implements each action.

All app/menu launches use acknowledged `ssap://system.launcher/launch`. Voice “guide” and “inputs” share these routes. Discrete HDMI voice commands still use `tv/switchInput`; Input does not guess an HDMI port. IR routes are unchanged.

Single-line text uses `enterkeyhint=send`; Enter submits once, with composition/repeat/pending guards. Failures preserve the draft. TV Enter stays separate. Air-mouse inactivity is configurable from 2 to 20 seconds, preserving the eight-second default; clicks and scrolling refresh activity.

Sources reviewed:

- [LG ConnectSDK pointer protocol](https://github.com/ConnectSDK/Connect-SDK-Android-Core/blob/master/src/com/connectsdk/service/webos/WebOSTVMouseSocketConnection.java): navigation, click, movement and scroll.
- [LG ConnectSDK TV service](https://github.com/ConnectSDK/Connect-SDK-Android-Core/blob/master/src/com/connectsdk/service/WebOSTVService.java): app launcher, Netflix, InputPicker/InputMgr alternative and discrete input/audio/TV APIs.
- [openHAB webOS binding](https://www.openhab.org/addons/bindings/lgwebos/): TV Guide launch ID and firmware/context caveats.
- [Extracted LG network-input key table](https://gist.github.com/ipaboy/2a2bcd95d4f5b114e4bdd968975635f4): retained consumer-key names, including DASH, LIST, SCREEN_REMOTE and AD.

No physical-TV commands or root/Homebrew/TV-setting changes were made during this audit.
