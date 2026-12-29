# TikTok phone remote

The phone remote lets your paired watch swipe short videos in TikTok or TikTok Lite on the phone. Watching clips directly on your watch and controlling a PC both work independently of this Android accessibility service.

1. On the phone, open WearTok’s TikTok remote. Read the disclosure and choose **Accessibility settings**.
2. In Android Settings, enable **WearTok TikTok remote** only if you want to allow this access. Android may restrict accessibility services for sideloaded apps. The rest of WearTok remains usable with the service disabled.
3. Return to WearTok and tap **Start**. Open TikTok or TikTok Lite in portrait and leave the video feed visible on the unlocked phone.
4. On the watch, choose the phone remote. Next swipes up, Previous swipes down, and volume changes the phone’s media volume. To pause or resume, tap the phone. The remote avoids tapping an unknown button or dialog.
5. Lock the phone or tap **Stop** in the setup dialog to end early. A session expires after 15 minutes. Turn off the service in Android Accessibility settings to remove its access entirely.

## How access is limited

Android grants broad window and gesture capabilities to an enabled service. WearTok checks the foreground package, focus and window bounds only when it receives a live watch command during an active session. It ignores accessibility event contents, never reads screen text and never captures screenshots. Its local session state lives in memory. A reply to the paired watch reports command status.

The package check can distinguish TikTok from another app. It cannot identify the video feed within TikTok, so a swipe can scroll another TikTok screen. Stop the session if you leave the feed. A keyboard, overlapping window, phone lock or inactive app can block a swipe. A successful swipe confirms Android dispatched the gesture. The video itself may remain unchanged if TikTok is paused, loading or displaying a different screen.

## Manual checks

- With the service off, check that the watch prompts you to set it up. With the service enabled and no active session, check that the watch asks you to start one.
- Start a session and switch to another app. Confirm that swipe and volume requests leave it unchanged.
- In TikTok, check both swipe directions and one media volume step. Send the pause command and confirm it requests manual control.
- Lock and unlock the phone. Confirm that the watch cannot control TikTok again until you start another session.

See Android’s [AccessibilityService API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) and [Wear OS MessageClient guide](https://developer.android.com/training/wearables/data/client-types). Before distributing a phone build on Google Play, review [Google Play’s accessibility declaration and consent requirements](https://support.google.com/googleplay/android-developer/answer/10964491).
