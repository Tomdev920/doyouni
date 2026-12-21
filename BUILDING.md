# Building Doyouni from a fresh clone

This is what someone needs to know that `build.sh` alone does not tell them.

## 1. Toolchain (exact versions matter)

| what | version | where the build looks for it |
|---|---|---|
| JDK | 11 or newer | on `PATH` (`javac`, `java`) |
| Kotlin compiler | 1.9.x | `$KOTLIN_HOME`, with `bin/kotlinc` and `lib/kotlin-stdlib.jar` |
| Android SDK build-tools | **34.0.0** exactly | `$ANDROID_SDK/build-tools/34.0.0` (`aapt2`, `d8`, `zipalign`, `apksigner`) |
| Android platform | **android-35** jar | `$ANDROID_SDK/android-35/android.jar` |
| python3 | any 3.x | on `PATH`, used by `tools/gen_icons.py` |
| zip, unzip | any | on `PATH` |

There is no Gradle, no AndroidX, and no dependency resolution: the whole app is the
Kotlin sources in `app/src/main/java/app/doyouni/` plus the platform jar. That is why
it builds in one shot on a plain machine.

## 2. Environment

```bash
export ANDROID_SDK=$HOME/sdk/android
export KOTLIN_HOME=$HOME/sdk/kotlinc
export KEYSTORE=$HOME/keys/doyouni-release.jks     # see section 4
export KS_PASS_FILE=$HOME/keys/ks-pass.txt         # file containing the password
export KEY_ALIAS=doyouni                           # default
export VERSION_CODE=88 VERSION_NAME=8.8            # bump both for every release
./build.sh
```

`build.sh` does everything: generates the launcher icons, compiles resources with
`aapt2`, compiles the Kotlin, builds the dex, gates it, aligns it and signs it. The
APK lands at `build/doyouni.apk`.

`pack.sh` is the packaging half on its own (reuses `build/classes` and `build/rcls`
from a previous `build.sh` run) when only the packaging or signing needs repeating.

## 3. The gates, and why they exist

`build.sh` refuses to produce an APK that would install and then show nothing:

- the Kotlin compile is run **without a pipe** and with `-J-Xmx1300m`. At the default
  heap the compiler runs out of memory, and piping it through `grep`/`|| true` hides
  that: you get a signed APK with no app classes and no error.
- at least 50 classes must exist before packaging.
- the built `classes.dex` is searched for `MainActivity`, `ChatScreen`, `Sync`,
  `Commit`, `Reminders`, `AlarmReceiver`, `BootReceiver` and `ActionReceiver`.
  If any is missing, the build stops.

If you change the build, keep those checks. They are the difference between a broken
build and a broken release.

## 4. The signing keystore

**It is not in this repository and must never be.** Anyone holding it can publish an
update to every install of this app.

What that means for a fresh clone: you can build, but you cannot ship an update.
- With the real keystore, a new APK installs straight over the old one and the user
  keeps their data.
- With a new or different keystore, Android treats it as a different app: the old
  install must be removed first, and uninstalling deletes the app's local data unless
  the user exported a backup from inside the app first.

So: keep the keystore and its password file outside the repo, in at least two places,
one of them offline. Back up `KEY_ALIAS` with it.

## 5. Versioning

`versionCode` must increase for every release or Android will refuse the update;
`versionName` is what people see. Both are passed as environment variables and
written into the manifest at build time, so nothing needs editing in the tree.

## 6. The web build

`web/index.html` and `web/download.html` are the two live pages, and `web/deploy/`
holds the route table and the deploy script. The APK the download page serves is
built by `build.sh` and is not committed. See `web/deploy/README.md`.

The web deploy needs a Cloudflare API token with Workers Scripts: Edit for the
account that owns the worker. That token is a secret and does not belong in the repo.

## 7. What is in the tree that the app needs at runtime

- `app/src/main/assets/Alexandria.ttf` and `Cairo.ttf` — the two fonts. Missing them
  changes how the whole app looks.
- `app/src/main/assets/ghost/*.mp4` — the four ghost clips the chat screen plays.
- `app/src/main/res/drawable-nodpi/ic_launcher_fg.png`, `ghost_tab.png`,
  `qr_download.png` — the launcher foreground, the tab icon and the QR printed on
  invoice cards. `tools/gen_icons.py` derives the launcher icon sizes from the
  foreground at build time.
