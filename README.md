<div align="center">

<img src="./.github/images/logo.png" alt="Yozora logo" width="96"/>

# Yozora

A video app for Android, based on [CloudStream](https://github.com/recloudstream/cloudstream).

[Download](https://github.com/BMCH444/yozora/releases) · Requires Android 6.0 or higher

</div>

## Download

Yozora 0.6.0 · [all versions](https://github.com/BMCH444/yozora/releases)

| Phone | File |
| --- | --- |
| Most phones | [arm64, 43 MB](https://github.com/BMCH444/yozora/raw/download/Yozora-0.6.0-arm64.apk) |
| Old phones | [armeabi-v7a, 42 MB](https://github.com/BMCH444/yozora/raw/download/Yozora-0.6.0-arm-old.apk) |
| Not sure, or the others do not install | [universal, 67 MB](https://github.com/BMCH444/yozora/raw/download/Yozora-0.6.0-universal.apk) |

## Features

Everything CloudStream does, with Yozora's own look:

* Extensions, bookmarks, downloads, subtitles and Chromecast.
* Films, series, anime and more in one place, genres, and one search over all sources, in any language.
* Subtitles in your language found by themselves when a video has none, without an account.
* One name for a title, whatever each source calls it.
* Up to three sources on the home screen, as if they were one.
* Downloads you can pause, cancel and delete, with a choice of exactly which episodes.
* A library with your lists, your own collections, history and downloads.
* Watch upright with the episodes under the video. Dead and slow links are changed by themselves.
* A night-blue theme, next to all of CloudStream's themes.
* No ads and no tracking.
* Installs beside CloudStream without touching it.

**Yozora comes without any video sources.** You choose which extensions to install, and you are responsible for using
them within the law where you live.

## Building

Use JDK 17 and run `./gradlew :app:assembleStableDebug`.

To release, set `versionName` and raise `versionCode` in `gradle/libs.versions.toml`, then push a tag with the same
version, such as `v0.1.0`.

## Credits

Yozora is built on the work of
[CloudStream's contributors](https://github.com/recloudstream/cloudstream/graphs/contributors). It is not affiliated
with CloudStream, so please report Yozora's issues here and not to them.

Yozora has no affiliation with the content providers available through extensions, and hosts no content.

The idea of finding Arabic subtitles automatically comes from autosub-ar by
[YasiiNeee](https://github.com/YasiiNeee). Subtitles come from OpenSubtitles and, with your own free key, from SubDL
and SubSource.

Genres use the TMDB API but Yozora is not endorsed or certified by [TMDB](https://www.themoviedb.org).

## License

[GPL-3.0](LICENSE), the same as CloudStream.
