# Anything for Android

Find any file on your phone the moment you start typing — by its name or by
the text inside it.

<p align="center">
  <a href="docs/demo.mp4"><img src="docs/demo.webp" width="880" alt="Anything for Android in two minutes: results on every keystroke, from names and from the text of documents; a result looked at in the app, its text with every match marked; words found in a photographed receipt and in a screenshot of a chat, and marked on the pictures; a misspelt word forgiven, and another spelling offered; one touch for a kind of file; the search language, the page that explains it, and the filters; names only and newest first; a PDF that was looked at coming first; two results deleted into the bin and taken back; a saved search and the recent ones under the empty box; the folders that are indexed; the first screen and the first reading of the storage; and the app by day"></a>
</p>

<p align="center">
  <sub>Two minutes of the app's own screens, searching a storage of 31,000 files. They were drawn on a computer, by the
  app's tests with the whole app behind them, not filmed on a phone: the phone around them is a drawing, and the text in the pictures
  was read by a stand-in for the phone's recogniser. <a href="scripts/demo">How it is made</a>.
  The same video in full size: <a href="docs/demo.mp4"><code>docs/demo.mp4</code></a>.</sub>
</p>

This is the Android app of [Anything](https://github.com/prash-p/anything),
the desktop search tool. It is the same search engine (`anything-core`, in
Rust) behind an interface written for a phone (Kotlin, Jetpack Compose).

> **Early days.** The app has been tried on a real phone and works well
> there; there is no release yet. See [Where it stands](#where-it-stands).

## What it does

- **Results as you type.** Every keystroke is a search of all names and of
  the text of all files that were read.
- **Names and contents together.** PDF, Word, Excel, PowerPoint,
  OpenDocument, RTF, e-books, web pages, plain text and source code; each
  result found by its text shows where the words are.
- **Reads the text in pictures and scans.** Photos, screenshots and scanned
  PDFs are found by the words in them (Latin script). The recogniser and
  its model are part of the app: no picture leaves the device.
- **Forgives typing mistakes.** `recieve` finds `receive`, and says so; and
  where a misspelling does find a file or two, "Did you mean receive?" is
  one touch away.
- **One tap for a kind of file.** Documents, images, audio, video, archives,
  folders — and filters of your own: a name for any piece of the search
  language, such as `in:Download ext:pdf modified:1y`. They can be changed,
  put in another order and taken away.
- **Search in one folder.** From a result that is a folder, or from the
  folder a file is in.
- **The search language of the desktop program.** `"annual report"`,
  `budget | forecast`, `-draft`, `*.pdf`, `ext:`, `type:`, `size:>10mb`,
  `modified:7d`, `in:camera`, `regex:` — with a page in the app that says
  how, whose examples can be touched.
- **Names only, text only, match case, whole words, regular expressions**,
  as the buttons next to the desktop's search box.
- **Newest files first** when nothing is typed; by best match, date, name or
  size otherwise.
- **Recent and saved searches.** The app remembers what was searched for
  (not every letter on the way there), and the star keeps a search for good.
  Both are under the empty search box.
- **Learns what you open.** Among results that match equally well, the files
  you opened before come first.
- **Pages as they look.** PDFs, scans and pictures are shown page by page in
  the app, with the words of the search marked on them; pinch to enlarge.
  Any file that was read can be shown as its text instead.
- **Step through the matches**, on the pages or in the text, as F3 does on
  the desktop.
- **Open, share, show in folder, copy the path.**
- **Several results at once.** Touch and hold to select; share, move, delete
  or copy the paths of all that are selected, rename the one.
- **Move files and folders** to another folder, also on a memory card. A name
  that is taken there is asked about — keep both, replace, leave it — and
  nothing is ever written over. A move can be taken back for two minutes.
- **Delete into a bin.** What is deleted, folders too, can be put back at
  once or from the bin for 30 days; what was replaced by a move goes there
  as well.
- **You say what is indexed.** Add folders and take them away, leave folders
  or names (`*.tmp`) out, have a folder found by name only, include hidden
  files.
- **Current.** The index follows changes of the storage while the app runs,
  catches up when it starts, and is brought up to date a few times a day
  while the app is closed. A first index of a full phone goes on when the
  app is left, with a notification that says how far it is.
- **A broken document breaks nothing.** Documents are read in a process of
  their own: one that crashes the reader, or takes forever, is found by its
  name, and everything else goes on.
- **Private.** The app has no permission to use the network. Nothing leaves
  the device.

## Where it stands

| | |
|---|---|
| Engine for Android (`arm64-v8a`, `x86_64`) | builds |
| Engine through JNI (search, pages of results, excerpts, corrections, suggestions, filters, settings, watching for changes, drawing pages, moving, the bin) | tested on a desktop JVM |
| Documents read in a process of their own, also when one breaks it | tested on a desktop computer; tried on a virtual phone |
| Text recognition: the engine asking the app for the words of a picture, through JNI | tested with a stand-in recogniser |
| Recent and saved searches | tested |
| Screens | drawn in tests |
| The app as it was before the process of its own and the parts of the next row | tried on a real phone, where it works well |
| Pages with the matches marked, search in a folder, filters of one's own, moving a file and taking that back, the bin | tried on a virtual phone (Android 14, `x86_64`), **not yet on a real one** |
| The release build, which is made smaller and loses what nobody seems to use | tried on the virtual phone: reading, text recognition, pages, the bin |
| Moving to a memory card, and the notification of a move that takes long | **not yet tried** on a device |

What is missing, roughly in the order it should come:

1. **The newest parts on real devices**: pages, moves to a memory card,
   the bin; also the permission screen of different makers, and how long a
   first index takes.
2. **Text recognition beyond Latin script.** ML Kit has recognisers for
   Chinese, Devanagari, Japanese and Korean, each a library of its own
   that would have to be in the app. Photos in HEIC are not decoded.
3. **What the desktop program has and the app has not:** finding files that
   are only in the cloud; "Open with" and "Exclude this folder" on a result;
   suggestions after `type:` and `ext:`; sorting by type or folder, and the
   other way round; settings for the size of the files that are read, for
   the spelling correction and for what the app remembers.
4. **The first release**: a signing key in the secrets of the repository
   (see [Releasing](#releasing)), a run of the release build on a phone,
   and for Google Play the declaration it wants for access to all files.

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
- `native/src/worker.rs` is the program that documents are read in and pages
  are drawn in: a process of its own, which the engine starts, gives files
  to and replaces when one of them breaks it (`worker.rs` in
  `anything-core`). Android lets an app run a program only from where its
  libraries are, so it is packed as one, `libanything_worker.so`; it loads
  the engine's library next to it and does nothing else. Should it not run
  on a device, documents are read in the app, and the index sheet says so.
- `native/src/trash.rs` is the bin: a folder `.AnythingBin` at the top of
  each volume, so that nothing has to be copied to go into it, with a note
  for each thing in it that says where it was. (The bin of Android itself
  takes only pictures, music and videos.) `native/src/moves.rs` is what the
  app is told of a move; the moving itself is `anything-core`'s, the same
  as on the desktop.
- `native/fontdb/` is a copy of the crate that finds fonts, which knew none
  on Android: a PDF that does not bring its fonts along would have been
  drawn without its text. See the README there.
- `native/src/jni.rs` is the thin layer the JVM calls. A failure is thrown
  as an exception with its reason; a panic does not cross into the JVM.
- `app/.../engine/` is the Kotlin side of that: `Engine` and its data
  classes. It uses nothing of Android, which is why it can be tested on a
  desktop JVM against the real native library.
- `app/.../ui/` are the screens. They are given their state and draw it;
  `SearchViewModel` holds the state and talks to the engine off the main
  thread.

- `MlKitReader` is the text recognition. The engine draws the page of a
  scan or decodes a picture and asks the app for its words
  (`engine/PageReader`, `native/src/reader.rs`): on Android the recogniser
  is a library that only the JVM can call. What was read is kept, so a
  file that moves is not read again.
- `Searches` are the recent and the saved searches, with the desktop
  program's rules for what counts as one. `IndexingService` keeps the app
  alive while much is indexed, and `CatchUpWorker` (WorkManager) brings the
  index up to date while the app is closed.

The app asks for access to all files (`MANAGE_EXTERNAL_STORAGE`; on Android
8 to 10, `WRITE_EXTERNAL_STORAGE`). Without it Android shows an app only its
own files and other apps' media, and there would be nothing to search. It
may show a notification while it indexes; it works the same if it may not.

It has no permission to use the network. ML Kit asks for one, to report how
it is used; the app's manifest takes that away again, together with the
parts of the library that would send the reports.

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
cd native && cargo test          # the session and the worker, on this computer
./gradlew testDebugUnitTest      # the engine through JNI, and the screens
```

`testDebugUnitTest` builds the engine for the computer it runs on and loads
it into the test JVM, so `EngineTest` calls exactly what the app calls.
`ScreensTest` draws the screens (Robolectric, Roborazzi) and leaves pictures
of them in `app/build/outputs/roborazzi`. `IconTest` draws the icon as a
launcher with round icons shows it, and holds its colours against those of
the desktop's icon.

The video at the top is made from pictures too: `DemoShots` runs the whole
app on a storage made for it and takes them, only when it is asked to. See
[`scripts/demo`](scripts/demo/README.md).

## Releasing

A release is signed with a key that is yours alone and that every later
release must be signed with too: Android installs an update only over an
app that was signed with the same key. Make it once, and keep the file and
its password somewhere that outlives your computer.

```sh
keytool -genkeypair -keystore anything-release.keystore -storetype PKCS12 \
    -alias anything -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=Anything for Android"
```

The release workflow finds the key in the secrets of the repository
(Settings, Secrets and variables, Actions), or with the GitHub CLI:

```sh
base64 -w0 anything-release.keystore | gh secret set RELEASE_KEYSTORE_BASE64   # macOS: base64 -i
gh secret set RELEASE_KEYSTORE_PASSWORD      # asks for the password
gh secret set RELEASE_KEY_ALIAS --body anything
```

(`RELEASE_KEY_PASSWORD` only if the key has another password than its
keystore, which one made as above has not.)

Then, for each release:

1. Say the version in `gradle.properties` (`anything.version=0.2.0`) and
   commit that. The number Android compares versions by follows from it.
2. Publish, in one of two ways:
   - **Actions → Release → Run workflow**, on `main`, with **Publish as a
     release** ticked. The workflow makes the tag `v0.2.0` at that commit
     itself.
   - or tag the commit `v0.2.0` and push the tag.

The workflow *Release* runs the tests, builds and signs, and makes a
GitHub release with

- `anything-<version>-arm64-v8a.apk`, for phones and tablets,
- `anything-<version>-x86_64.apk`, for emulators and Chromebooks,
- `anything-<version>.aab`, the app bundle that Google Play wants,
- `SHA256SUMS`.

Started by hand without **Publish as a release** it builds the same files
and keeps them with the run without releasing anything: the way to try a
release build on a phone first.

To build a signed release on your own computer, say where the key is:

```sh
export ANYTHING_KEYSTORE=/path/to/anything-release.keystore
export ANYTHING_KEYSTORE_PASSWORD=...
export ANYTHING_KEY_ALIAS=anything
./gradlew assembleRelease bundleRelease
```

Without these the release build is made all the same, unsigned.

For Google Play, upload the `.aab`. With Play App Signing, Google signs
what users get with a key it keeps, and the key above is the *upload key*
that proves the bundle is yours. What else Play asks for before the app is
on it, and what to answer, is in [`play`](play/README.md): the
declarations, the listing with its pictures, the testers. Its privacy
policy is [`PRIVACY.md`](PRIVACY.md).

## Working on the engine

The engine is `anything-core` from the Anything repository, at the commit
named in `native/Cargo.toml`: release 0.13.1 and what the app needs that is
not in a release yet. With the next release of Anything the app should name
that release instead. To work on both at once, point cargo at your
checkout of it for one command, without committing that:

```sh
cd native
cargo test --config 'patch."https://github.com/prash-p/anything".anything-core.path="/path/to/anything/crates/anything-core"'
```

Cargo says that the patch was not used when your checkout is of another
version than `Cargo.lock` names; `cargo update anything-core` with the same
`--config` helps.

What the engine needs for Android goes into the Anything repository, so
that the desktop programs and the app keep one engine.

## License

MIT, as Anything itself. See [LICENSE](LICENSE).
