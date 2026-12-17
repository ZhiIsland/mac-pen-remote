# Mac Pen Remote

An independent Android fork of [Open Screen Sharing](https://github.com/nekohasekai/open-screen-sharing), based on commit `da5b851dc45c7f396a89cafaadcb6fb311c7f26a`. This fork is not affiliated with the upstream author or Edovia Screens. The original GPL-3.0-or-later license and attribution remain in [LICENSE](LICENSE).

## Android 1.1.0-pen.10

- [键盘、S Pen、画中画、隐私与 Mac Helper 使用说明](docs/android-privacy-and-helper.md)
- [网络模式、重连与卡顿恢复](docs/android-network-controls.md)

The optional Mac Helper is built separately using `./MacHelper/build.sh`. Ordinary screen sharing and local pen controls work without it.

## Pen controls

- Pen tip without the side button: normal left click and drag.
- Hold the primary pen side button, then touch and lift: right click.
- Hold the primary pen side button, then drag: vertical or horizontal scrolling, without opening a context menu.
- Near-screen hover: press and release the side button without moving for a right click; hold it and move the pen above the screen to scroll. This can be disabled separately.
- Releasing the button stops scrolling. A cancelled contact is consumed until pen-up, so it cannot become an accidental left drag.
- Hover exit, pen contact and window focus loss cancel pending hover actions. Lifting the pen after a contact cannot produce an additional hover right click from the same held button.
- A movement threshold prevents hand jitter from turning a right click into scrolling. Cancellation never generates a right click.
- Settings → Control → S Pen side-button scrolling restores the original right-button drag behavior when disabled.
- Settings → Control also offers pen scrolling at 0.5×, 1× or 2× speed and an optional reversed direction, applying to both hover and tip scrolling.
- Tip scrolling uses normalized pressure for a smoothed speed adjustment. Hover scrolling accelerates with movement speed. Both have optional direction locking to reduce sideways drift.
- A 2.5× local magnifier appears after a 350 ms hover pause without the side button and follows slow movements. It uses the existing GPU picture rather than downloading extra frames.
- Optional palm protection cancels existing finger gestures and rejects new fingers while the pen is hovering or touching, plus 150 ms after leaving. It can be disabled for mixed finger/pen input.
- A stationary 650 ms hover button hold opens a quick menu by default. Hold and double-click can be mapped to the menu, keyboard, toolbar, Mission Control or Show Desktop. Double-click is off by default to retain instant single right-clicks; enabling it adds a 300 ms single-click delay.
- Settings → Control → Test pen sensors provides a local test grid for pressure, tilt, orientation, distance and side-button events. It sends no input to the Mac and keeps samples only in memory. Advertised tilt/distance axes are not automatically treated as usable controls.
- Window loss, detach and session replacement cancel queued pen actions, preventing old holds or clicks from affecting a later connection.
- If Samsung intercepts the side button, disable **Open Air command with Pen button** in the device's S Pen settings. The exact name varies by One UI version.

These controls work through ordinary VNC and Apple VNC. Pressure changes scrolling locally; pressure and tilt are not forwarded as drawing tablet input to the Mac. Real S Pen hardware validation is still required. See [Chinese controls and validation notes](docs/s-pen-controls.md).

## Touch and mouse controls (pen.4)

- Customize and reorder the pen menu under Settings → Control. Editing shortcuts include Copy, Paste, Cut, Undo, Redo, Select All, Find, application switching and Escape. Saved Quick Input sequences are available in a submenu.
- Start a locked left drag at the pointer, lift and reposition your pen/finger, then use End drag or the panel's left button to release. A visible mouse panel is shown while a drag is locked. Focus loss, backgrounding, input reset and session replacement clear the latch.
- The movable one-handed mouse panel provides relative pointing, a vertical scroll area, left/right/middle buttons, keyboard access, drag locking and a finger-mode switch. Its normalized location is saved and constrained to the available display area; it hides while the software keyboard is visible.
- Fingers can use relative trackpad movement or direct pointing. The pen retains direct positioning. Selecting a finger mode or starting a locked drag switches off native touch.
- Relative pointer speed can be set from 50% to 200%, with optional acceleration. The previous speed curve is retained by default.

These additions use the existing input protocols and do not require a Mac helper. Automatic keyboard pop-up based on remote focus is not included. See [Chinese pen.4 usage and device validation notes](docs/control-enhancements.md).

**Galaxy S25 Ultra:** Samsung removed Bluetooth/BLE and Air Actions from its S Pen. This fork uses Android's near-screen stylus hover/button events; it cannot receive distant button presses or motion gestures. See [Samsung's S25 Ultra S Pen guidance](https://www.samsung.com/us/support/answer/ANS10004602/). Actual hover-button delivery depends on One UI and its Air Command settings; test on the phone before relying on it.

## High Performance recovery

An authenticated connection now waits up to 12 seconds for its first displayed picture. This includes negotiation, incoming video, decoding and presentation. When it times out, or the media stream reports a network/silence failure, the Android client reconnects once using standard VNC and shows a notice. It keeps the saved High Performance preference, so a later session can try it again. A disconnected/replaced session cannot trigger an obsolete timeout. Background sessions wait until the app returns to the foreground before recovering.

This is recovery, not UDP tunneling: it cannot make Apple's High Performance media cross an incompatible TCP-only forwarding gateway. See [network notes](docs/high-performance-forwarding.md).

## Build and validate

Requires the upstream Android toolchain (JDK 21, Android SDK 37, Android NDK, Kotlin CLI 2.4.10 on PATH with KOTLIN_HOME set) and Go 1.27.5 or later.

```sh
make lib_android
./gradlew :OpenScreenSharingAndroid:assembleDebug :OpenScreenSharingAndroid:testDebugUnitTest :OpenScreenSharingAndroid:lintDebug
```

The app installs as `io.github.zhiisland.macpenremote`, with the name **Mac Pen Remote** and a distinct icon. It can coexist with the original app. Debug APKs are test builds, not production-signed releases. Source and corresponding APKs should be distributed together under the upstream license.
