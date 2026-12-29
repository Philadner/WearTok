# WearTok watch guide

Choose **TikTok** to watch videos or **Remote** to control a phone or PC.

- **For You** requests recommendations from your [linked phone](browser.md). Go back to the menu and reopen For You to resume the same clip while the queue is in memory. Use **Refresh feed** to request a new batch or reopen **Last sync**.
- **Public clips** and creator lookup work without signing in. These lists can be short. [Public playback](tiktok.md) depends on what TikTok makes available to the watch.
- **Inbox** holds links and offline videos sent from a phone or [Windows](../companion/README.md). For an offline clip, try MP4 with H.264 video and AAC audio. Phone transfers allow 64 MiB per file and keep up to 80 items within 512 MiB.
- The player keeps the screen awake during playback. Long sessions, especially with streaming over mobile data, can drain the watch and phone batteries.

## Watch controls

| Gesture | What happens |
| --- | --- |
| Tap once | Show or hide the player controls. A short delay distinguishes a single tap from a triple-tap |
| Double-tap the video with controls hidden | Show a solid red heart as soon as the gesture is recognised. Request a like through the linked browser. Double-tapping again never removes a like. An error appears if the site can’t confirm it |
| Tap the centre or side icons | Play or pause, previous or next |
| Drag the ring around play/pause | Preview the time and release to seek on a seekable video |
| Swipe up or down | Slide to the next or previous video |
| Turn the crown | Slide between videos by default. Turn the crown to scroll inside menus |
| Move slowly or flick | A slow drag needs about a third of the screen. A fast flick can commit at about 12%. A haptic tick marks the change when vibration is enabled. Smaller movements spring back |
| Double-pinch your fingers in the air | Slide to the next TikTok or advance the remote item. Requires a supported watch with the system gesture enabled, worn and awake |
| Pinch or spread two fingers on the display | Switch between fit and fill. The choice is remembered |
| Triple-tap | Switch the crown between video scrolling and volume |
| Tap the speaker in the overlay | Switch crown modes. The right-edge arc shows WearTok volume and the percentage appears during adjustment |
| Hold a playing video | Play at 2× speed until you lift your finger. Each new player session starts muted. Use the speaker button or triple-tap and turn the crown to adjust volume |
| Swipe left | Slide in video details, reactions, comments, sharing, phone handoff and framing controls |
| Swipe right | Close details from outside the share row. From For You, return directly to the TikTok menu. Other players return to their list |

## Account actions

On the phone, enable **Allow watch actions** when you link. If the current link is read-only, stop it and link again. The phone can stay locked.

Swipe left on a public video. The panel follows your finger. Tap **any caption**, even a short one, to switch from curved text to straight lines and reveal the like, comment, save and share counts. A dash marks an unavailable count. Tap again to collapse. Pull down at the top until the refresh icon appears and release to check account state and sharing suggestions again.

### Reactions and comments

- A double tap only likes. A filled heart, gold bookmark or tick indicates an existing like, favourite or follow. Tapping an inactive heart, bookmark or follow button acts immediately. A question mark means the phone could not verify that state. Tap it to retry the check.
- Tap the speech bubble for comments. Each card shows the author above the text when available. Scroll near the end to fetch another batch of up to 12 top-level comments. **Write comment** accepts up to 150 characters and shows a review before posting.
- The player prepares the next video independently while the phone checks account state, creator photo and comments. Scrolling away discards results for the previous clip.

### Share a video

**Tap a photo to share immediately.** The horizontal row shows up to 12 suggestions from TikTok. These can include accounts you follow as well as friends. The suggestions can differ from the phone app. The blue **@** opens manual handle entry with review when TikTok offers a searchable picker.

WearTok uses TikTok’s own Share menu. It checks the intended recipient again before pressing a separate Send button if one appears. It keeps suggestions in memory for five minutes and reuses overlapping suggestions across videos. Pull down to request a fresh list.

A green message names a completed action. Tap red text for details. **Check TikTok before retrying an unverified share** because the first attempt may have succeeded.

The phone icon [opens the post via a notification](video-handoff.md). The framing button toggles fit and fill.

## Remote mode

| Destination | Controls | Requirements |
| --- | --- | --- |
| Phone · TikTok | Next, previous and phone media volume. Double pinch advances | Enable WearTok's optional accessibility service and start a 15-minute session. Keep TikTok or TikTok Lite open in portrait on an unlocked phone. Locking stops control. Play/pause stays on the phone |
| PC · Media | Play/pause, next, previous and volume. Double pinch advances | Pair by QR code or private link and approve on the PC. The phone relays commands over the same private network. No ADB needed for media keys. Pairing codes last 3 minutes and sessions last up to 12 hours |

## Windows and browser tools

- The desktop app and command line send ordered queues of up to 80 links or MP4s over ADB. Replacing the queue leaves earlier MP4s in watch storage.
- The Chrome or Edge extension imports a feed from the selected browser tab. Review, reorder or remove entries on the PC. A separate 15-minute PC feed link lets the watch request fresh snapshots. Scroll or reload the linked tab to expose more cards.
- A browser bookmark can export selected recommendations on Android or desktop. Copy the list, share it to the phone app or save a text file for desktop import.
- Optional tab mirroring streams a chosen Chrome or Edge tab, with optional tab audio, using FFmpeg and ADB. The linked extension supports previous, next and play/pause. Expect some delay. Everything visible in the shared tab is included. Protected video may appear blank.
