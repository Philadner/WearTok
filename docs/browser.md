# Link TikTok For You

Open **WearTok → TikTok For You** on Android. The built-in browser has its own session. Sign in there and check that recommendations are visible. TikTok opens in desktop layout by default. Pinch to zoom or choose **Use mobile**. Check the displayed host before entering credentials. If a provider declines embedded login, try another option offered by TikTok.

## Send once or keep linked

**Send feed** lets you review and send a snapshot of up to 40 public video titles and links. Reopen it on the watch under **TikTok → Refresh feed → Last sync**. Alternatively, use the [browser bookmark](home.md) or send individual posts.

For live refreshes, tap **Link watch**. Choose 15 minutes, 1 hour, 3 hours or 24 hours. The default is 24 hours. Choose **Allow watch actions** only if you want the watch to use your signed-in account for comments, likes, favourites, follows and direct shares. **Tapping a suggested recipient sends immediately.** Tap **Link** and allow notifications.

When linking, WearTok can use a batch from the visible phone feed for the first minute. It can read cards with their own links or a shared creator panel next to the active video. The watch requests subsequent videos from a separate background page.

On your watch, open **TikTok → For You**. New batches load as you approach the end of the queue, provided TikTok supplies more posts. Use **Refresh feed → From phone** to start fresh.

## Background use

The phone runs a foreground service while linked. When you browse, the watch signals activity about every 30 seconds. The phone can reuse its browser pages between requests and releases them after roughly 65 seconds without activity. The link remains available until it expires or you stop it. Opening a page again after an idle period can take longer. Android can reclaim the process and network access can change while the screen is off.

Stop from the notification or the browser’s **Stop** button. **Clear** also removes browser cookies, cache and site storage. Copies already sent to the watch remain there.

## Privacy and troubleshooting

- Sign-in credentials and the browser session stay on the phone. Feed requests send titles and public links to the watch. The watch requests video from TikTok and its media hosts. A signed-in recommendation can still fail if the video is restricted.
- With actions enabled, the phone can also send names, profile pictures, comments and account state to the watch. Actions can affect your account while the phone is locked. Keep both devices under your control.
- If refresh stalls, check the phone notification, open the feed on the phone and complete any challenges. Check watch connectivity, then try **From phone**. A local MP4 in Inbox can still play offline.
- If a reaction shows a question mark, pull down in the social menu. Website changes can temporarily break individual controls.

## Debugging share and favourite requests

The debug companion keeps the last 20 status, suggestion, share or favourite results in private app storage. Each entry contains a duration and fixed stage codes. A new request after 15 minutes of inactivity starts a new history. The history excludes names, URLs, message text and page content. On the paired development computer, use `adb -s PHONE_SERIAL shell run-as uk.me.phi.weartok cat shared_prefs/action_trace.xml` to inspect it. A share reaches `confirming` after recipient selection and `submitted` after pressing Send. Neither stage confirms delivery. Check TikTok before retrying an unverified share.
