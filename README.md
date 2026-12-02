# Youtobe Patched

**Youtobe Patched** builds **YouTube** and **YouTube Music** for CorePatch ROMs using upstream Morphe patches.

<!-- latest-stable:start -->
## Latest published Stable release

- Morphe patches: **v2.4.0**

| App | Published version |
|---|---:|
| YouTube | **21.30.216** |
| YouTube Music | **9.30.53** |

[Download latest release](../../releases/latest)
<!-- latest-stable:end -->

See **[SUPPORTED.md](SUPPORTED.md)** for the complete stable + experimental compatibility matrix.

## Build behavior

- Original package name is preserved.
- Original signing certificate identity is preserved for CorePatch ROMs.
- Original launcher icon is preserved.
- The patched settings section is named **Youtobe Patched** (based on Morphe).
- GmsCore support is disabled.
- Clone app is disabled.
- Spoof signature is disabled.
- Custom branding and app icon patches are disabled.
- **Disable Play Store updates** is explicitly enabled for both apps.
- The APK manifest `versionCode` is set to `2147483647`; Morphe patches app-side `PackageInfo` version reads to use the original code.
- Build validation fails if the update-blocking patch is not present in Morphe's applied-patches report.

For YouTube and YouTube Music, this keeps the stock Google Play Services sign-in path instead of redirecting to GmsCore.
The Play Store update-blocking patch is not effective when the app is installed using root mounting; it can also cause app-specific issues. Existing release APKs are unchanged until rebuilt.

## In-app Stable updates

The existing patch update notice checks this project's GitHub Releases when the app opens (at most once every 24 hours per app). It checks only a complete Stable release and offers the matching APK, including rebuilds with the same app and patch versions. The update button opens the APK download; installation is manual. No background service, automatic download or MicroG is required. The Youtobe Patched About page displays installed app/patch/build date, a manual check, an automatic-update switch, and project/upstream links. The new About screen uses English; other Morphe settings retain upstream translations. The existing update-notice setting shares the same preference; Dev is treated as Stable only.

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

Builder and local modifications: GPL-3.0 (see [LICENSE](LICENSE)). Upstream Morphe code retains its own GPL-3.0 and additional terms (see [NOTICE](NOTICE)). Google's applications are not licensed by this repository. Earlier license grants are unaffected; see [LICENSE-MIT](LICENSE-MIT) and Git history.
