# Etesian Store

An open-source app store for Android, in a look inspired by the Nokia N9. It installs and updates apps from
F-Droid-format repositories: F-Droid is built in, and you can add others (IzzyOnDroid, Guardian Project, your own) in
Settings.

It is the store of the [Etesian](https://github.com/Etesian-design) ROM, and it also installs on any phone with
Android 12 or later.

## Installing

Download the latest `EtesianStore-<version>.apk` from [Releases](https://github.com/Etesian-design/store/releases)
and open it. Each release lists the APK's SHA-256.

## How installing works on your phone

| | On Etesian | On any other Android |
|---|---|---|
| First install of an app | No question | Android asks you to confirm |
| Updates of apps Store installed | No question | No question, where Android allows it |
| Removing an app | No question | Android asks you to confirm |

On other phones Android first asks you, once, to allow Store to install apps. Store takes you to that setting; switch
it on, come back and install. If you leave Store while an app downloads, the confirmation waits in a notification.

Every download is checked before it is installed: a repository's catalogue must be signed with that repository's key,
and each APK must match the SHA-256 the catalogue gives. Only HTTPS addresses are accepted.

## Building

```
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest
```

Store uses Etesian's shared UI libraries ([android-ui](https://github.com/Etesian-design/android-ui)). With a checkout
of that repository in `../etesian-android-ui` (or anywhere, with `-PuiDir=<path>`) they are built from source. Without
one, Gradle takes the published packages from GitHub Packages, which needs a token even for public packages: set
`GITHUB_PACKAGES_TOKEN` (classic, `read:packages`) in your environment. `-PpublishedUi` forces the published packages.

The repository also has an `Android.bp`, for building Store inside an Android (LineageOS) tree as a system app.

## Contributing

Commits follow [Conventional Commits](https://www.conventionalcommits.org) (`npm install` adds the local check).
`feat` and `fix` commits make a release.

## Licence

AGPL-3.0-only with additional terms: see `LICENSE`, `ADDITIONAL-TERMS.md`, `NOTICE` and `TRADEMARKS.md`.
