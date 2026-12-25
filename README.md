# Booru Viewer

A small, fast Android booru viewer, safe-for-work by default. Android 8.0+ phones and tablets.

[Support on Ko-fi](https://ko-fi.com/wafflesforfun)

## Features

- Masonry grid with prefetching, and 90/120 Hz scrolling where the display supports it
- Tag suggestions as you type, ranked by post count, from the selected site
- Zoomable images, GIF and video playback
- Favorites, saving to `Pictures/BooruViewer` or `Movies/BooruViewer`, and a tag details sheet
- Low, Medium and Highest quality, with bounded caches
- Built-in sources plus your own sites
- Adapts to tablets, landscape and split screen

## Sources

| Preset | NSFW off | NSFW on | Sign-in |
|--------|----------|---------|---------|
| Danbooru (default) | safebooru.donmai.us | danbooru.donmai.us | no |
| Safebooru | safebooru.org | safebooru.org | no |
| Gelbooru | gelbooru.com | gelbooru.com | API key and user ID |
| Konachan | konachan.net | konachan.com | no |
| Yande.re | yande.re | yande.re | no |
| e621 / e926 | e926.net | e621.net | no |
| Rule34.xxx | unavailable | api.rule34.xxx | API key and user ID |

Custom HTTPS sites can use the Danbooru, Gelbooru, Moebooru or e621 API style. Suggestions are
simply not shown if a custom site has no tag lookup.

### Gelbooru and Rule34 API keys

1. Make an account on [gelbooru.com](https://gelbooru.com) or [rule34.xxx](https://rule34.xxx) and sign in.
2. Open **My Account → Options** and find **API Access Credentials**. Generate a key if there is none.
3. In the app, open **Settings**. Enter the **API key** and **user ID** under that source and tap save.
   Rule34 appears only with NSFW on.

Keys are stored unencrypted in the app's private storage and sent only to that source.

## Safety

- NSFW is off by default. Only the safest rating is requested (`rating:general` on Danbooru and
  Gelbooru-style sites, `rating:safe` on Moebooru, `rating:s` on e621), and anything else is
  dropped on the device. "Safe" on Moebooru and e621 is looser than Danbooru's "general".
- Turning NSFW on asks you to confirm you are 18 or older.
- Posts tagged as sexualizing minors are never shown, in either mode, and this is not a setting.
  The same list applies to tag suggestions. Adult-rated posts with no tags are hidden.
- With NSFW off, adult tags are also left out of suggestions. Tag lookups carry no rating, so this
  goes by the tag's name and can miss some.
- Filtering depends on each site's tagging.

## Build

Needs JDK 17+ and Android SDK platform 37.1. Point the build at your SDK with `ANDROID_HOME` or a
`local.properties` file containing `sdk.dir=...`.

```powershell
.\gradlew.bat test lint assembleDebug assembleRelease
```

### Signing a release

Create a key once and keep it, and its password, backed up outside the repository:

```powershell
keytool -genkeypair -v -keystore "$HOME\keys\booru-viewer-release.jks" -alias booru-viewer -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Booru Viewer"
```

Then copy `keystore.properties.example` to `keystore.properties` and fill it in, or set the
environment variables named there. The signed, minified APK is written to
`app/build/outputs/apk/release/app-release.apk`. Without a key the build produces
`app-release-unsigned.apk`, which cannot be installed.

## Layout

| Path | Contents |
|------|----------|
| `domain/` | `Post`, content rules, quality tiers, source presets, tag completion |
| `data/` | Site adapters, tag lookup, paging, viewer file cache, saving, settings, favorites |
| `ui/` | Grid, search box, viewer, video player, details sheet, settings |

## Quality

Low uses previews, Medium samples, Highest originals. The grid uses the sample for originals
over 25 megapixels or 20 MB. Videos and GIFs are still images in the grid.

## License

[MIT](LICENSE)

## Limits

- Animated PNG and WebP show a still frame.
- AVIF needs Android 12+ and cannot be tile-zoomed.
- A post already in `Pictures/BooruViewer` or `Movies/BooruViewer` is not saved again.
- Image memory and thumbnail cache limits apply after a restart.
- Sankaku is not included: its image links expire, which would break favorites.
