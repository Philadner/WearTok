# Continue a video on your phone

Allow phone notifications for WearTok. Choose the phone handoff for a public video on your watch. Tap the **Open TikTok video** notification on your phone. Android opens the link in the associated app or browser. Sign in there if needed, then use the platform’s controls to like, favorite or send a message yourself.

The phone handoff only posts a notification. The separate [swipe-left menu](features.md#account-actions) needs an opt-in link for account actions. This feature works with the TikTok accessibility remote disabled. Only the most recent notification is kept. It expires after 15 minutes.

The watch sends the public link in a live Wear OS message to the connected phone. The receiver accepts exact HTTPS video link formats for TikTok, including its supported short links. A short link is resolved by the destination app or browser when tapped. Offline files and direct media streams have no public post to hand off.

## Check the handoff

1. With phone notifications disabled, request a video and check that the watch prompts you to enable them.
2. Allow notifications, request a TikTok video, then request a different video. Verify that only the latest notification remains and no app opened automatically.
3. Tap the notification. Check that it opens the expected post and leaves all account actions to you.

Android’s [notification permission guide](https://developer.android.com/develop/ui/views/notifications/notification-permission) describes the permission prompt. If just this category is blocked, enable **Watch video links** under WearTok’s phone notification settings.
