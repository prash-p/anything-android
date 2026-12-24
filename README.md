# Anything for Android

Find any file on your phone the moment you start typing — by its name or by
the text inside it.

This is the Android app of [Anything](https://github.com/prash-p/anything),
the desktop search tool. It is the same search engine (`anything-core`, in
Rust) behind an interface written for a phone (Kotlin, Jetpack Compose).

> **Early days.** The app builds, the engine is tested through the same calls
> the app makes, and the screens are drawn in tests — but it has not yet been
> run on a device. See [Where it stands](#where-it-stands).

## What it does

- **Results as you type.** Every keystroke is a search of all names and of
  the text of all files that were read.
- **Names and contents together.** PDF, Word, Excel, PowerPoint,
  OpenDocument, RTF, e-books, web pages, plain text and source code; each
  result found by its text shows where the words are.
- **Forgives typing mistakes.** `recieve` finds `receive`, and says so.
- **One tap for a kind of file.** Documents, images, audio, video, archives,
  folders.
- **Newest files first** when nothing is typed; by best match, date, name or
  size otherwise.
- **Learns what you open.** Among results that match equally well, the files
  you opened before come first.
- **Open, share, show in folder, copy the path** — and read the text of a
  file as the index has it, with the words of the search marked.
- **Current while it is open.** The index follows changes of the storage
  while the app runs and catches up when it starts.
- **Private.** The app has no permission to use the network. Nothing leaves
  the device.

## Where it stands

| | |
|---|---|
| Engine for Android (`arm64-v8a`, `x86_64`) | builds |
| Engine through JNI (search, pages of results, excerpts, corrections, settings, watching for changes) | tested on a desktop JVM |
| Screens (search, results, nothing found, first screen, text of a file) | drawn in tests |
| Debug APK | builds |
| The app on a phone or an emulator | **not yet tried** |

What is missing, roughly in the order it should come:

1. **A run on real devices**, and what that turns up: the keyboard, the
   permission screen of different makers, how long a first index takes.
2. **Indexing while the app is closed.** Android stops an app that is not in
   front. The index is brought up to date when the app is opened; a first
   index of a full phone should go on in a foreground service (with a
   notification), and later changes be picked up by a scheduled job.
3. **Text in scans and photos (OCR).** The desktop programs use the
   recogniser of the system; here that is ML Kit, which needs a recogniser
   of its own in `anything-core`. Photos are most of what a phone holds, so
   this should only ever run while charging.
4. **Parsers in a process of their own.** On the desktop a document is read
   by a second process, so a parser that crashes or hangs on a broken file
   harms nothing. An app cannot start itself a second time; the Android way
   is an isolated service. Until then documents are read inside the app.
5. **Choosing folders.** Everything on the shared storage is indexed, but
   for what Android lets no app read (`Android/data`, `Android/obb`). There
   is no screen yet to add or leave out folders.
6. **A release**: signing, a release build in CI, and the declaration that
   Google Play wants for access to all files.

32-bit devices (`armeabi-v7a`) are left out on purpose.

## How it is built

```
native/   the engine for the app: a Rust crate, anything-core behind JNI
app/      the app: Kotlin and Jetpack Compose
```

```
 Compose screens ── SearchViewModel ── Engine (Kotlin) ── JNI ── session.rs ── anything-core
```

- `native/src/session.rs` is the engine as the app sees it, in plain Rust:
  one session for the life of the process, asked with plain values and
  answered with JSON. It keeps the results of the last search, so the next
  page of them is not another search, and it makes a search that is still
  running give up when the next one is asked. Positions of matches leave it
  counted the way a `String` of the JVM counts.
- `native/src/jni.rs` is the thin layer the JVM calls. A failure is thrown
  as an exception with its reason; a panic does not cross into the JVM.
- `app/.../engine/` is the Kotlin side of that: `Engine` and its data
  classes. It uses nothing of Android, which is why it can be tested on a
  desktop JVM against the real native library.
- `app/.../ui/` are the screens. They are given their state and draw it;
  `SearchViewModel` holds the state and talks to the engine off the main
  thread.

The app asks for access to all files (`MANAGE_EXTERNAL_STORAGE`; on Android
8 to 10, `READ_EXTERNAL_STORAGE`). Without it Android shows an app only its
own files and other apps' media, and there would be nothing to search.

## Building

You need:

- JDK 17 or later,
- the Android SDK with the platform `android-37.2` and the NDK
  `29.0.14206865` (on the command line:
  `sdkmanager "platforms;android-37.2" "ndk;29.0.14206865"`),
- Rust 1.96 or later with the Android targets, and `cargo-ndk`:

  ```sh
  rustup target add aarch64-linux-android x86_64-linux-android
  cargo install cargo-ndk --locked
  ```

Then:

```sh
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug           # onto a connected device or emulator
```

Gradle builds the engine with cargo (the task `cargoNdkBuild`). The first
build compiles the search engine and the document parsers for each ABI and
takes a good while; after that only what changed is built. To build for one
ABI only:

```sh
./gradlew assembleDebug -Panything.abis=arm64-v8a
```

## Tests

```sh
cd native && cargo test          # the session, on this computer
./gradlew testDebugUnitTest      # the engine through JNI, and the screens
```

`testDebugUnitTest` builds the engine for the computer it runs on and loads
it into the test JVM, so `EngineTest` calls exactly what the app calls.
`ScreensTest` draws the screens (Robolectric, Roborazzi) and leaves pictures
of them in `app/build/outputs/roborazzi`.

## Working on the engine

The engine is `anything-core` from the Anything repository, at the release
named in `native/Cargo.toml`. To work on both at once, point cargo at your
checkout of it for one command, without committing that:

```sh
cd native
cargo test --config 'patch."https://github.com/prash-p/anything".anything-core.path="/path/to/anything/crates/anything-core"'
```

What the engine needs for Android goes into the Anything repository, so
that the desktop programs and the app keep one engine.

## License

MIT, as Anything itself. See [LICENSE](LICENSE).
