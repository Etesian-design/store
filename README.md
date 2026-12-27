# Etesian Store

An open-source app store for Android, in a look inspired by the Nokia N9. It installs and updates apps from two kinds
of sources:

- **GitHub repositories.** Add an app's repository in Settings (`owner/name`, or its github.com address) and Store
  installs its newest release and keeps it up to date. Etesian's own apps are there from the start: Launcher, Glance,
  Messaging, Contacts, Calendar, Feeds and Browser, and the app for Cloud Companion.
- **F-Droid-format repositories.** F-Droid is built in, and you can add others (IzzyOnDroid, Guardian Project, your
  own) in Settings.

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

Every download is checked before it is installed. Only HTTPS addresses are accepted.

- **F-Droid-format repositories:** the catalogue must be signed with the repository's key, and each APK must match the
  SHA-256 the catalogue gives.
- **GitHub repositories:** Store remembers the key that signed the first release it sees of an app, and refuses a
  later release signed with another key unless it carries Android's proof of a key rotation. The app then stays at the
  release before it, and Settings says why. When a release publishes `<apk>.sha256`, the APK must match it. Etesian's
  own apps must be signed with the Etesian app key, and Cloud Companion with its own.

## GitHub repositories

- Store takes the newest release that has an APK for your phone: one for its processor, else a universal one.
  Pre-releases only if you switch them on for that repository.
- An app's name, icon, version and permissions come from the APK itself, so Store downloads it when you add the
  repository, and when a new release may be an update of an app you have.
- GitHub answers sixty requests an hour for one network without an account. Store asks once per repository and only
  whether anything changed, which GitHub doesn't count. If you follow many repositories, a personal access token
  (no permissions needed) in Settings raises the limit.

## Updating apps by itself

Etesian's apps, Store included, are updated without being asked, on Wi-Fi and while charging. Settings has switches for
both conditions, for Etesian's apps, and for every other app (off at first).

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
