# LG command research and voice catalog

19 November 2026. Research and mock tests only. No current TV power state is inferred from this research. There is no universal list guaranteed across all LG models, regions, installed apps and firmware. The catalog below separates commands wired in this build from additional protocol capabilities. Primary sources are linked at the end. Actual TV support and new IR codes remain unverified on the user's devices.

## Implemented English voice commands

With a TV connection, commands use the selected TV's network control, except sleep timer and TV on, which retain IR semantics. Normal OK follows the selected IR/Wi-Fi button method; active main-wheel air-mouse selection is a pointer click. Without a connection, a known equivalent uses the phone's IR blaster. Aim at the TV. A sent IR signal cannot confirm execution. Unavailable IR equivalents produce a connection-required message; no guessed sequence or power toggle substitutes for them.

| Say | Connected behavior | Disconnected IR fallback |
| --- | --- | --- |
| volume up / volume down | One audio volume step | VOL+ / VOL− |
| set volume to thirty / volume 30 | Set volume 0–100 | None; needs connection |
| mute | Toggle MUTE button | Toggle MUTE |
| unmute | Explicit mute=false | None; a toggle cannot guarantee unmute |
| channel up / next channel | CHANNELUP | CH+ |
| channel down / previous channel | CHANNELDOWN | CH− |
| change channel to ninety five / channel nine five | Open tuner channel 95 | TV key, 9, 5, OK |
| Netflix / open Netflix | Launch Netflix | Netflix shortcut |
| Prime / Prime Video / Amazon Prime | Launch Amazon app | Prime shortcut |
| live TV / TV / television | Launch live-TV app | Consumer TV-input key, 0x0f |
| Rakuten TV / movies | Launch ui30 | Rakuten shortcut |
| Disney Plus | Launch Disney+ app | Disney+ shortcut |
| YouTube | Launch YouTube | None established |
| Apple TV | Launch Apple TV app | None established |
| browser / web browser | Launch TV browser | None established |
| inputs / input / show inputs / source | Launch InputPicker; older InputMgr after explicit rejection | Input key |
| HDMI one/two/three/four | Switch HDMI_1–4 | Discrete HDMI1–4 codes |
| home / go home | HOME | Home |
| back / go back | BACK | Back |
| exit | EXIT | Exit |
| up/down/left/right, optionally “move” | Directional button | Directional key |
| okay / select / enter | Selected IR/Wi-Fi button method | OK |
| settings / open settings / quick settings | TV MENU (not phone Settings) | TV Settings |
| guide / TV guide | Launch com.webos.app.tvguide | Guide |
| channel list | LIST | List |
| information / info | INFO | Info |
| play / resume, pause, stop | Playback button | Matching playback key |
| rewind / fast forward | REWIND / FASTFORWARD | Matching playback key |
| subtitles / captions / toggle subtitles | Toggle CC | Toggle captions; no explicit on/off claim |
| red/green/yellow/blue button | Color button | Matching color key |
| more actions | SCREEN_REMOTE | More Actions |
| audio description | AD toggle | Existing AD/SAP mapping |
| sleep timer | IR sleep-timer key; opens/cycles TV UI | Same IR key; no duration inference |
| press zero/one/two…nine | Digit button | Digit key |
| turn screen off / turn off the screen | Display-only screen off, TV stays active | None established |
| turn screen on | Restore display while TV is active | None established |
| turn TV off / turn off the TV | TV standby via system/turnOff | Discrete power-off 0xc5 |
| turn TV on | Discrete IR power-on 0xc4 | Same IR command |

App names can be prefixed with open, launch, start, watch, switch to, or go to. HDMI may be spoken as “H D M I one”. “Inputs” opens the picker; “HDMI two” selects a specific port. Generic device names such as “console” need a future per-TV input alias. Number words and digits work; channel numbers are bounded to 1–9999. Tuner channels and box/app channels are different; switching an external box's channel is not promised.

Known app IDs used: netflix, amazon, com.webos.app.livetv, youtube.leanback.v4, ui30, com.disney.disneyplus-prod, com.apple.appletv, com.webos.app.browser. These are documented by existing client projects but can differ by country/app generation (for example older Prime packages). A failed launch is reported, not described as success. Fetch installed-app/input lists on each TV when testing resumes before adding arbitrary names or assuming every app is present.

No automatic retry or IR replay follows a timeout: a network command may already have executed. IR fallback is selected before sending based on connection state. The only request fallback after an explicit error is the display service's known 404 legacy variant.

## Verified mappings and their limits

The original LG buttons retain their working codes. Additional consumer IR mappings are NEC address 0x04 at 38 kHz:

| Feature | Command byte |
| --- | --- |
| TV input | 0x0f |
| HDMI1 / HDMI2 / HDMI3 / HDMI4 | 0xce / 0xcc / 0xe9 / 0xda |
| Stop / Rewind / Fast forward | 0xb1 / 0x8f / 0x8e |
| Exit / Info / Captions / Sleep | 0x5b / 0xaa / 0x39 / 0x0e |
| Disney+ shortcut | 0x31 |
| Discrete TV on / off | 0xc4 / 0xc5 |

LG manuals publish the TV/HDMI, media, captions and discrete power codes. The modern app shortcut comes from the published webOS IR extraction. Features depend on model/region; a source label is not a device test. HDMI “FactoryHdmi” internal Qt names refer to discrete input selection in the manuals; no service-menu action is attached to these mappings. Screen off has no verified direct IR equivalent here. Energy Saving is not an equivalent; it can change picture settings rather than just blank the display.

Channel fallback is a bounded IR sequence (at most TV + four digits + OK), serialized at the normal 110 ms cadence. It can switch away from an app to the tuner. A newer explicit manual IR key cancels the remaining sequence. No screen command becomes TV standby, no unknown app becomes a different shortcut, and no factory reset/service code is added.

## Broader protocol capabilities researched

These are reference capabilities, not all exposed as voice commands:

| Category | Available interfaces / follow-up |
| --- | --- |
| Capability discovery | api/getServiceList; confirm methods on the actual TV rather than treating another firmware's list as universal |
| Audio | audio/getVolume, getStatus, volumeUp/Down, setVolume, setMute; query sound output before investigating external ARC limitations |
| Apps | listApps/listLaunchPoints, applicationManager/launch, launch/close web apps; discover installed IDs and titles before generic app-name launching |
| Inputs | tv/getExternalInputList, tv/switchInput; record actual ports and custom names |
| Tuner and guide | tv/getChannelList, getCurrentChannel, openChannel, channelUp/Down, channel/program info; device permissions and regional tuner data vary |
| Playback | media.controls/play/pause/stop/rewind/fastForward; app support varies, remote-style button events are separate |
| Pointer and remote | getPointerInputSocket; move, scroll, click, and button names; no per-move ACK is established |
| Text | registerRemoteKeyboard, insertText, deleteCharacters, sendEnterKey; requires focused supported text field |
| Display power | tvpower/power/turnOffScreen and turnOnScreen; older tv.power equivalents only on missing-method response |
| TV power | system/turnOff; wake needs a supported separate path such as IR or configured Wake-on-LAN, not a live connection to a sleeping TV |
| Notifications | createToast and notification APIs; not needed for voice execution, no extra on-TV notification tests now |
| TV information | system/getSystemInfo and update/getCurrentSWInformation; collect firmware versions tomorrow |
| Picture/sound/system settings | Private Luna services and root/Homebrew may expose more; not a blanket supported SSAP interface. No arbitrary settings, service-menu or reset commands enabled |
| LG assistant | Phone offline commands are distinct from injecting audio into LG's native assistant; that path remains unverified |
| STB key | Original Magic Remote opens a Yes/No Universal Remote setup prompt. Current IR STB byte agrees with published mapping but has not reproduced the prompt. Investigation stays open |

The maintained aiowebostv button catalog also lists AD, SAP, ASPECT_RATIO, RECENT, RECORD, TELETEXT, TEXTOPTION, zoom and other TV-specific keys. Their presence in a client list does not guarantee every TV/app handles them. Recording, zoom/3D, arbitrary settings and hidden service keys are not voice-enabled without a clear requested behavior and verified mapping. Current visible remote buttons retain their mappings and dual-function handling.

## Primary references

- [LG Connect SDK service API](https://connectsdk.com/en/latest/apis-and/and-webostvservice.html)
- [LG Connect SDK implementation](https://github.com/ConnectSDK/Connect-SDK-Android-Core/blob/master/src/com/connectsdk/service/WebOSTVService.java)
- [Maintained aiowebostv endpoint definitions](https://github.com/home-assistant-libs/aiowebostv/blob/main/aiowebostv/endpoints.py)
- [Maintained aiowebostv remote-button catalog](https://github.com/home-assistant-libs/aiowebostv/blob/main/aiowebostv/buttons.py)
- [LG manual with TV, captions, HDMI and discrete IR codes](https://www.lg.com/us/support/products/documents/32LC50CB_Manual.pdf)
- [LG manual with media/HDMI IR codes](https://gscs-b2c.lge.com/downloadFile?fileId=KROWM000255920.pdf)
- [Published webOS IR extraction](https://gist.github.com/ledoge/ab78723efdaa00e6815e30d1792790fd)
- [Client implementation and app aliases](https://github.com/griches/lgtvremote-cli/blob/main/lgtvremote_cli.py)
- [openHAB binding's app/input discovery documentation](https://v42.openhab.org/addons/bindings/lgwebos/)
- [Older-webOS screen-service compatibility report](https://github.com/home-assistant/core/issues/183602)

See VOICE-COMMANDS.md for offline model packaging and validation, and STB-RESEARCH.md for the unresolved setup-prompt difference.
