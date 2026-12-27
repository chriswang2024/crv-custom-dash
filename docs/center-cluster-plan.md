# CR-V instrument cluster plan

[Open the interactive study](cluster-preview.html) in a browser. Select Music, Guidance, Turn only or Yield to Honda. The surround approximates the owner's photo for placement. Only the center content would be drawn by the app.

## Recommendation

Use Honda's Navigation page as a context-sensitive media and guidance view. Keep the factory gauges, clock, outside temperature, odometer and other pages intact. The first milestone is a parked test that can **tell when to get out of the way**. Make the visual redesign opt-in only after that test succeeds.

## Evidence from the 2026-12-14 parked session

The MY16ADA reported two 800 × 480 Android displays at approximately 60 Hz. Android calls display 1 HDMI. Honda reports the corresponding meter output under LVDS. The names alone do not establish the physical wiring. A display 1 capture contained the app's idle card with no instrument surrounds. The photo with music playing shows how the factory instruments frame the card. These observations support targeting the center only. They do not establish ownership of every physical pixel.

We sampled Honda's ExternalDisplayOutService while the owner changed pages. These are diagnostic observations, not app callbacks.

| Observed state | Current content | Displaying ID | Interrupt request | IsInterruput |
|---|---|---|---|---|
| Voice recognition | VR 68 | VR 68 | VR 68 | true |
| Navigation | TURN_BY_TURN 67 | TURN_BY_TURN 67 | NONE 63 | false |
| Between pages | NONE with varying IDs | NONE 63 | NONE 63 | false |
| Audio | AUDIO 64 | AUDIO 64 | NONE 63 | false |
| Back on Navigation | TURN_BY_TURN 67 | TURN_BY_TURN 67 | NONE 63 | false |

The misspelling in the table matches the diagnostic field. The separate `INTERRUPT CURRENT` stayed at 50 after voice recognition ended. A remembered interrupt ID alone would give the wrong answer. The roughly one-second sampling interval cannot resolve short events or measure callback latency.

On Navigation, ExternalDisplayApService also reported `ContentId:67 InterruptStatus:0` in its steering-switch status. This second source needs comparison across all states. The two services may report different things during interruptions.

Window Manager placed our window at layer 211000 above factory windows near 181000. The app currently decides to show by ignition and draws an opaque cover at x 100–700, y 0–240. Even a small card can obscure a larger region. **We have no evidence that every warning takes priority or generates a page event.** Keep testing parked. Do not trigger dangerous conditions to test warnings.

## Layout contract

Work in display 1 coordinates. The earlier ruler test confirmed labels across x 80–620 at three heights from about y 40–175. Target x 110–600, y 46–176, centered near x 355. Preserve the existing 130 × 130 artwork at (140, 46). Check the last row and outer bounds in person before expanding. The current split panel extends to y 206 after its offset. Avoid using that bottom margin for essential information.

| Highest matching condition | What appears |
|---|---|
| Disabled, ignition off or unknown, wrong page, interruption, invalid display or uncertain state | Dismiss the entire presentation immediately, including the black cover. |
| Reliable maneuver without media, or maneuver too wide for the split | Large arrow, distance and road across the strip. Handle words-only banners. |
| Reliable maneuver with media | Give the left side to the turn. On the right show 68 px art, up to two lines of title and one artist line. Remove album and timer. |
| Media alone | Preserve current adaptive title sizing. Left-align metadata, use a muted accent sampled once per cover for progress, and omit unknown times. Without art, center the text. |
| No usable content | Return the page to Honda. No empty timer or placeholder. |

Keep a true black base. Use a fixed cool accent for directions so album changes never recolor navigation. Use the existing captured arrow and text masks. The preview uses typeset examples. The real app cannot infer street names, arrival times or turn urgency from these pixels. Fit by measured bitmap dimensions. Never clip the distance to preserve a song title. No continuous animation, scrolling titles or extra capture loops. A short metadata fade is optional after profiling. Never fade out over factory content.

## Implementation order and acceptance tests

1. **Observe page changes without drawing.** Add a separately enabled diagnostic reader following the lifecycle of `IgnitionReader`. The exported `com.mitsubishielectric.ada.appservice.strgsw.StrgSwApService` has no manifest service permission on this build. Its library exposes `IStrgSwApService.registerStrgSwStatusCallback`, `IStrgSwStatusApServiceListener.onNotifyStrgSwStatus(StrgSwStatusData)`, and getters for content ID, interrupt status and interrupt info. Verify normal app access, initial delivery, disconnect handling and unregister behavior. Use status only. Leave button routing and priority listeners untouched. Compare timestamped numeric changes to the two factory services below. Check Navigation → Audio → Navigation, menu, voice recognition, volume and track popups, sleep and reconnect. If a factory interruption is missed, keep the new overlay disabled and investigate a more reliable source. ADB dumps are a test reference only.
2. **Separate source lifetime from window lifetime.** In `CardService`, start the existing `NavReader` when enabled, ignition is on and Navigation is confirmed clear, even if the window is absent. Retain its CarPlay foreground check. Run `SongReader` independently of the presentation. Stop capture and clear stale maneuvers on loss of eligibility. Reject late callbacks from the previous session. Do not let a 2.5 s or 10 s banner hold override a factory interruption. Reopen only with positive, current page evidence and usable content. Test a turn arriving from idle, a paused track, service death and a rapid page round trip. An event-only listener needs a verified initial snapshot and liveness strategy before relying on it.
3. **Render offline first.** Add a pure layout selector and test its priority table. Reuse `ClusterView`, `SplitCard` and the existing song and navigation inputs. Add demos with long names, missing art, missing duration, both Maps layouts, words-only instructions and arrival. Check 800 × 480 output against the photo. Assess the minimum masking needed for the factory heading and grid with the card disabled while parked. Keep other pixels transparent. If masking still conflicts with factory content, leave the feature off.
4. **Parked integration.** Compare the instrument cluster with the app disabled and enabled for every transition in step 1. Record any flash, overlap, delayed dismissal or stale turn. Check daylight and night legibility, the settings off switch, boot and wake. Compare memory, CPU and CarPlay responsiveness during the same route preview with each layout. The observed 0.6% app CPU sample was a single snapshot and excludes work in separate capture processes. It cannot predict navigation performance. Passing parked checks does not prove warning visibility in driving conditions.

### Lifecycle detail

Today the navigation callback rejects every result when `presentation == null`. Replace that check with the active reader session check so a first maneuver can open the window. Move `MainActivity.closeIfOpen()` out of the presentation-dependent ignition-off branch. The settings screen must still close at shutdown even if the card was already dismissed. Stop the reader explicitly in `onDestroy()` even when there is no window.

## Optional signals

- **Illumination** looks promising. The vehicle-info interface already used for ignition exposes `registerMeterIllStatusCallback` and `onNotifyMeterIllStatus(int)`. Check the values against the actual meter at several parked brightness settings. Check whether Honda already dims the whole output before adding dimming. Default to fixed contrast.
- **Climate** is deferred. `IAirConditionerManager` has a display-data callback. `AirConditionerDisplayData` includes driver and passenger settings and fan volume. The installed VehicleCoordinationService requires `VEHICLE_RW`, absent from the dashboard app's grants. Header fan-interrupt action names do not establish readable temperature data. Only consider a brief read-only indication if a permitted source is verified against the panel, and never displace guidance.
- Leave full maps, replacement gauges, range, climate commands and steering-button overrides outside this version.

## Reproduce the page check

Run with an already connected ADB client. Filter the output locally because the full dumps can include unrelated phone and audio details.

```powershell
& $adb shell dumpsys activity service com.mitsubishielectric.ada.app.externaldisplay/.ExternalDisplayOutService |
    Select-String '^\s+(CURRENT :|Displaying Id|Interrupt Request Id|Operation Status IsInterruput|NORMAL CURRENT|INTERRUPT CURRENT)'
& $adb shell dumpsys activity service com.mitsubishielectric.ada.appservice.externaldisplay/.ExternalDisplayApService |
    Select-String '^\s+sStrgSwStatusData'
```
