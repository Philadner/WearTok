# Double pinch during playback

On a Pixel Watch 3 or newer running Wear OS 7, enable **Double pinch** in the watch's gesture settings. Open a playlist with multiple clips. While the player is visible and the screen is awake, pinch your thumb and index finger together twice with your watch hand. TikTok slides to the next video. Remote sends Next to the selected device.

The watch decides which physical gesture corresponds to its primary action. Another device may use a different movement or have no gesture support. Touch controls remain available.

## Integration

The watch manifest declares the optional `wear-sdk` shared library. [Pinch.kt](../watch/src/main/java/me/uk/phi/weartok/ui/Pinch.kt) loads the public [Wear SDK GestureInputManager](https://developer.android.com/reference/com/google/wear/input/GestureInputManager) at runtime. It subscribes to `ACTION_PRIMARY` on the activity's foreground view. This keeps the project compatible with compile SDK 36 and devices where the Wear SDK is missing.

Call `start()` when the player is visible and resumed. Call `stop()` when the activity pauses or the player closes. Both methods tolerate repeated calls. An event already queued for a previous session is ignored. The system detects the pinch and the app receives the resulting action without processing raw motion data.

## Manual checks

With the watch on your wrist and the screen awake, use the [official Wear OS gesture test commands](https://developer.android.com/training/wearables/compose/one-handed-gestures#test-and-debug-gestures-with-adb).

```sh
adb shell cmd IWearGestureService get-supported-actions -readable
adb shell cmd IWearGestureService get-active-gestures -readable
adb shell cmd IWearGestureService gesture DoublePinch
```

Confirm the local primary action maps to DoublePinch, then check that one injected gesture slides forward one clip in TikTok. Return to the library and confirm the player no longer handles gestures. Reopen the player, switch away and back, then check that the action still fires once. Try a physical pinch separately to check detection on the wrist.
