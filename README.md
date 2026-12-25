# AirHand — Mobile Hand-Gesture Phone Controller (Android)

Control your entire Android phone **touchlessly** using real-time front-camera hand tracking (21 3D landmarks via **MediaPipe Hand Landmarker**, running 100% on-device offline).

## Gestures Included

| Hand Gesture | Default Phone Action |
|---|---|
| **Point (Index finger)** | Move floating air cursor across the screen |
| **Quick Pinch (Thumb + Index)** | Tap / open apps, press buttons |
| **Hold Pinch + Move** | Long-press & **drag / move app icons** across your home screen |
| **Wave Left / Right** | Swipe Left / Right (switch home pages, carousels, tabs) |
| **Wave Up / Down** | Scroll down / up (feeds, Reels/Shorts, browser) |
| **Peace Sign ✌️ (hold)** | Go Home |
| **3 Fingers Up (hold)** | Open Notifications |
| **Fist ✊ (hold)** | Open Recents / App Switcher |
| **Open Palm ✋ (hold)** | Pause / Resume gesture control |
| **Thumb Up / Down (hold)** | Volume Up / Down |

Every wave and held pose can be remapped inside the app (including **Back**, **Quick Settings**, **Play/Pause Media**, **Lock Screen**, and **Take Screenshot**).

## Architecture

- **`core/OneEuroFilter.kt`** — Adaptive low-pass smoothing for steady yet responsive cursor movement.
- **`core/GestureEngine.kt`** — Pure-Kotlin 21-landmark state machine with palm-scale-normalized pinch detection, hysteresis, velocity-based swipe detection, and continuous hold/drag transitions.
- **`vision/HandLandmarkerHelper.kt`** — Wraps `com.google.mediapipe:tasks-vision` in `LIVE_STREAM` mode using the bundled offline `assets/hand_landmarker.task` model.
- **`service/HandTrackingService.kt`** — Foreground CameraX service with Pause/Resume/Stop notification controls.
- **`service/GestureAccessibilityService.kt`** — System-wide `AccessibilityService` dispatching real taps, swipes, **chained continuous long-press drag strokes** (`willContinue = true`) so launchers let you pick up and move apps, and global navigation actions.
- **`service/CursorOverlayView.kt`** — Non-touchable floating overlay displaying cursor ring, pinch lock indicator, drag trail, toast feedback, and optional mini skeleton bubble.
- **`ui/MainActivity.kt` + `HandPreviewView.kt` + `GestureSandboxView.kt`** — Control panel with permission checklist, live hand skeleton calibration preview, built-in draggable app sandbox, tuning sliders, and custom gesture mapping.

## Build & Install

```bash
cd AirHand
gradle testDebugUnitTest assembleDebug
```

The debug APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

Install over USB:
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### First-time Phone Setup
1. Open **AirHand** and tap **Allow** for Front Camera access.
2. Tap **Enable** next to **Accessibility Control** → enable **AirHand Gesture Control**.
   - *Android 13+ sideload tip:* If the toggle is greyed out, open **App Info → AirHand → ⋮ (top right) → Allow restricted settings**, then come back and enable it.
3. Tap **Start Hand Gesture Control** and test moving icons inside the built-in **Practice Sandbox**, then go Home and control your whole phone!

## Privacy
All camera processing runs strictly on-device with the bundled MediaPipe model. No frames are recorded, uploaded, or stored, and `GestureAccessibilityService` explicitly disables screen content retrieval (`canRetrieveWindowContent="false"`).
