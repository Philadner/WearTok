# WearTok for Windows

Install the watch app first. For direct watch transfers and tab mirroring, use Python 3.10 or newer with Tkinter and [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) on PATH. Pair the watch over Wireless debugging, then connect using the port on its main Wireless debugging screen. Check `adb devices -l` for a watch marked `device`.

Open **WearTok.cmd** or run `python desktop.py`. Enter the watch's ADB serial when more than one device is connected.

## Send a queue

Paste individual video links, one per line, or use **Add MP4s** to add local videos you have permission to transfer. Edit the lines to set playback order. **Send to watch** replaces the desktop queue with up to 80 items. Public links still need a working network connection and a video the watch can access. H.264 MP4 with AAC is a good choice for local playback.

For the command line, run commands from this directory. Substitute real links and file paths.

```powershell
python send.py tiktok "https://www.tiktok.com/@creator/video/VIDEO_ID"
```

The sender copies each MP4 to the app's external files directory using a content hash as its name. The new queue becomes visible after all files finish uploading. Replacing a queue leaves previously sent MP4s on the watch. Removing the watch app clears its app-specific data.

## Import recommendations

1. In Chrome or Edge, open the extensions page, enable **Developer mode** and choose **Load unpacked**. Select the `companion/extension` folder. Pin **WearTok**.
2. In the PC companion choose **Import browser feed**. A private local page opens. Leave it open.
3. In the same browser profile, visit [TikTok For You](https://www.tiktok.com/foryou). Sign in there if desired. Click the extension while viewing that feed.
4. Review the imported lines in the desktop app. You can remove or reorder individual entries. Keep the first line intact. Click **Send to watch**.

The extension collects up to 40 rendered video titles and canonical links on that click. Its badge shows the number found. A question mark usually means the site has no recognizable cards or the companion session is inactive. For TikTok, the extension can also use public player IDs paired with creators and initial For You posts included with the page. When no posts are available try tab sharing. The watch receives a snapshot and resolves videos independently. Private or account-restricted videos may fail.

You can also paste a WearTok feed export into the companion or use a saved export.

```powershell
python send.py tiktok --home "weartok-fyp.txt"
```

The first line must be `WEARTOK_FYP_V1`. Subsequent lines contain a canonical video URL, a space and a single-line title up to 120 characters. The snapshot replaces the desktop recommendations, leaving your manual queue intact.

## Refresh recommendations from your wrist

For a temporary connection, click **Link feed for 15 min**. Keep the local page open. In the same browser profile, click the WearTok extension on **TikTok For You**. If you've updated the extension files, reload the extension first.

The **FEED** badge means the watch can now request snapshots directly, without reviewing each import on the PC. Open **TikTok → Refresh feed → From PC** on the watch. Each request collects up to 40 displayed video titles and links from the chosen tab. Scroll or reload that tab on your PC for different recommendations. The extension reads cards only when requested. It never requests cookies, session tokens or browser history.

Click the extension again on the linked tab, stop in the desktop app or close the local page to end sharing. Consent expires after 15 minutes. The companion removes its ADB reverse mapping and session file on normal exit. A disconnected watch may retain an expired session file. If a force-close leaves a stale mapping, check `adb reverse --list` for `tcp:18765 tcp:18762` before removing it with `adb reverse --remove tcp:18765`.

## Mirror a browser tab

This optional mode uses your existing browser session. Install FFmpeg with libx264 and AAC on PATH. In the desktop app click **Share a browser tab** or run `python mirror.py tiktok`.

- Use Chrome or Edge. Narrow the browser window around a portrait feed before sharing to keep the video large on your wrist.
- Click **Choose a tab**, select just the video tab, and include tab audio if wanted. The watch opens automatically after the first segments are ready.
- To use playback controls from your wrist, install the extension as described above and click its icon on that same video tab. The **ON** badge confirms the link. Click again to unlink. The browser controls remain usable.
- Keep the PC, the local companion page and the video tab open. Stop sharing from the browser or desktop. This removes the temporary ADB tunnel and leaves the watch connected.

Everything visible in the chosen tab is shared, including pop-ups. The watch can request previous, next or play/pause in the explicitly linked tab. The extension uses the site's playback buttons or scrolling, which can vary with layout and browser updates. Expect a few seconds of streaming delay. Protected media may appear blank.

Tab capture uses the browser's tab picker. A private loopback page passes captured WebM chunks to FFmpeg, which keeps a rolling HLS playlist in a temporary directory and preserves the frame proportions. The watch reads it through an ADB reverse mapping from TCP 18761 to localhost 18762 using a random per-session URL. Import and mirroring share the local port, so use one at a time. If a force-close leaves a stale reverse mapping, check `adb reverse --list` and remove only WearTok's mapping with `adb reverse --remove tcp:18761`.

## Control PC media from the phone or watch

This feature uses the linked Android phone and a trusted private LAN. It works independently of ADB.

1. Run **Prepare remote.cmd** once. It installs the optional Python dependencies in `.venv` and opens WearTok. Use **WearTok.cmd** next time.
2. Click **Phone remote**, choose the PC's private network address and press **Start pairing**. Keep the PC on the same LAN as the phone. If Windows asks about access, restrict it to trusted private networks.
3. In the WearTok phone app open **Link a PC**, scan the QR or paste the private pairing link. Keep the code private. If you use the clipboard, remember that clipboard history or sync may retain the link.
4. Check the requesting phone's IP on the PC and click **Approve phone**. The phone can now relay watch media controls to Windows. Use **Stop and close** to revoke access.

Only play/pause, previous, next, volume up and volume down are supported. Windows chooses which media player receives media keys. The server binds to the selected private IPv4 address on TCP 18764. The phone verifies the temporary HTTPS certificate against the fingerprint in the pairing code. A code lasts three minutes and becomes unusable once exchanged. The server accepts the approved phone's IP and session token until the remote window closes or twelve hours elapse. Pair again after either device changes network address.

## Local checks

Run `python -B -m unittest -v` here or `.\.venv\Scripts\python.exe -B -m unittest -v` after remote setup. The integration tests use loopback with synthetic media and simulated ADB and media-key targets. FFmpeg and FFprobe enable the stream test. The optional remote tests require the Python cryptography package.

Run `node --test test_extension.mjs` to check extension tab selection, playback commands and feed imports against simulated browser tabs.
