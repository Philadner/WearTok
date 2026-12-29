# Take your For You feed to the watch

Open [the setup page](../home-export/setup.html) as a local file in your browser. If GitHub shows the source, download the file first. The page works offline.

1. On Android, copy the bookmark address. In Chrome, edit a bookmark, name it **WearTok** and paste the address into its URL field. On desktop, drag the link on the setup page to the bookmarks bar.
2. Visit [TikTok For You](https://www.tiktok.com/foryou) in that browser. Sign in on the site for your own recommendations. Scroll to load some videos.
3. Run the bookmark. In Android Chrome, type **WearTok** in the address bar and tap the saved bookmark suggestion. On desktop, click the bookmark.
4. Review the titles and links. Uncheck any you want to keep private. On Android, choose **Share** and select WearTok, or choose **Copy** and paste the list into the app. Tap **Send to watch**. On desktop, choose **Save** for a text file or **Copy** for the clipboard, then import it with the desktop companion.

This captures up to 40 unique links from rendered feed cards or the first public posts included with the TikTok For You page. Repeat to refresh. The bookmark makes no network calls, reads no cookies or account state and sends nothing until you choose an action. The exported titles and links reveal your interests, so treat the clipboard and saved files accordingly.

Some browsers block bookmarks with JavaScript. Some layouts hide links, especially the TikTok mobile feed. The bookmark skips cards without a matching video link and visible title. It cannot verify public availability from the page alone. If a clip is restricted, the watch may be unable to play it. Share individual public links directly when a site blocks batch export.

## Format and tests

The UTF-8 text starts with one line containing `WEARTOK_FYP_V1`. Each subsequent line holds a canonical HTTPS video URL, a space and the title, limited to 120 Unicode code points. The phone verifies the site and ID and ignores duplicate or invalid rows.

Run these from the repository root with Node.js 20 or newer to rebuild and test the standalone setup page. Both the bookmark and the desktop extension use the same extraction functions.

    node home-export/build.mjs
    node --test home-export/home.test.mjs
