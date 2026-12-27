# Youtobe Patched

**Youtobe Patched** builds **YouTube** and **YouTube Music** for CorePatch ROMs using upstream Morphe patches.

<!-- latest-stable:start -->
## Latest published Stable release

- Morphe patches: **v2.8.0**

| App | Published version |
|---|---:|
| YouTube | **21.35.448** |
| YouTube Music | **9.35.54** |

[Download latest release](../../releases/latest)
<!-- latest-stable:end -->

See **[SUPPORTED.md](SUPPORTED.md)** for the complete stable + experimental compatibility matrix.

## Build behavior

- Original package name is preserved.
- Original signing certificate identity is preserved for CorePatch ROMs.
- Original launcher icon is preserved.
- The patched settings section is named **Youtobe Patched** (based on Morphe).
- MicroG support is disabled.
- Clone app is disabled.
- Spoof signature is disabled.
- Custom branding and app icon patches are disabled.
- **Disable Play Store updates** is explicitly enabled for both apps.
- The APK manifest `versionCode` is set to `2147483647`; Morphe patches app-side `PackageInfo` version reads to use the original code.
- Build validation fails if the update-blocking patch is not present in Morphe's applied-patches report, or if the output APK package (checked with `aapt`) is not the original package name.

For YouTube and YouTube Music, this keeps the stock Google Play Services sign-in path instead of redirecting to MicroG.
The Play Store update-blocking patch is not effective when the app is installed using root mounting; it can also cause app-specific issues. Existing release APKs are unchanged until rebuilt.

## In-app Stable updates

With automatic checks enabled, each foreground session checks this repository's latest complete Stable release. Rebuilds on the same day are compared by build revision. About only shows Update for a confirmed newer APK. It preserves the localized current status and hides the row while the result is unknown. Tapping Update rechecks the release before opening the direct download.

The update dialog offers a direct GitHub download or a cancellable in-app download on Android 10+. The latter checks the release size and SHA-256 before publishing the file to Downloads. Android handles installation with user confirmation. If the app cannot request installation, open the saved APK in Downloads. Older Android versions use the direct download link.

## Release output

Each upstream Morphe patches version has one **Youtobe Patched Release** for YouTube and YouTube Music.
New patch versions trigger both Stable builds. Successful APKs are published independently, failed apps are retried later, and older releases are preserved.

APK filenames use Vietnam build date in `DDMMYY` format, with no `NeedCorePatch` suffix:

- `YouTube-<version>-patch-<patch>-DDMMYY.apk`
- `YouTube-Music-<version>-patch-<patch>-DDMMYY.apk`

The workflow checks Morphe's supported Stable targets once per day (09:13 Vietnam time).
A new Morphe patch version publishes successfully built Stable APKs. A newer supported
Stable app version updates only that app in the current release. Otherwise, it stops after the check.

## Status legend

- 🟢 **Stable** — recommended target.
- 🧪 **Experimental** — supported upstream, but not the recommended stable target.

[Morphe patches (upstream)](https://github.com/MorpheApp/morphe-patches/releases/latest) · [GitHub Releases](../../releases)

> **Branding:** Youtobe Patched is the project/release name. Original package names, signing identity and launcher icons remain unchanged for CorePatch compatibility. Release tags `morphe-*` are preserved for version-history compatibility.

## License

Builder and local modifications: GPL-3.0 (see [LICENSE](LICENSE)). Upstream Morphe code retains its own GPL-3.0 and additional terms (see [NOTICE](NOTICE)). Google's applications are not licensed by this repository. Earlier license grants are unaffected; historical notices are retained in [NOTICE](NOTICE) and Git history.
