# The demo video

`docs/demo.webp` at the top of the README, and `docs/demo.mp4`, the same in
full size, are made by what is in this folder.

The pictures of the app in the video are of the real app: its activity, its
view model and its engine, searching a storage that is made for the
purpose. What the screens say — the results and where the words are in
them, the numbers of files, the searches that are remembered — is what the
app said. Every picture is of what the touch or the letter before it did.

What the video is not:

- **The screens were drawn on a computer, not filmed on a phone**, by the
  test `DemoShots`, the way `ScreensTest` draws them (Robolectric), only
  with the whole app running behind them. So the times in the line under
  the search box are a computer's, and the video says nothing of how fast
  a phone is.
- **The text in the pictures was read by Tesseract.** On a phone it is ML
  Kit, which does not run on a computer; Tesseract stands in for it behind
  the same interface (`PageReader`). What was found in the photographed
  receipt, the screenshot of a chat and the scanned letter, and where the
  app has marked it on them, is what Tesseract read there.
- **The colours of a page are put in the order of a phone.** The engine
  draws a page with its red first, which is how a bitmap of a phone takes
  it; a bitmap of these tests, on a computer, has its blue first.
  `PhoneBitmap` in `DemoShots.kt` exchanges the two on the way in, so that
  a photograph looks in the video as it looks in the app on a phone.
- **The phone is drawn**: the case around the pictures, the bars of the
  system above and below them, and the finger. No keyboard is shown, and
  no touch where a page is left with the phone's own button for going
  back.
- **No filter is made.** The page of the filters is shown, the dialog that
  makes a new one is not: a box to type into in a dialog never comes to
  rest in these tests.
- **The first reading of the storage is shown faster than it was**, and
  says so. It is shown towards the end, though it happened first.
- **The photos, videos and music of the storage are stand-ins**: the
  beginning of such a file, as long as one would be. The documents, the
  receipt, the screenshot and the scan are real files of their kinds.

## To make it again

1. **A storage to search.** A few dozen files written for the video (the
   papers of a journey to Lisbon, a photographed receipt, a screenshot of a
   chat, a scanned letter, invoices, reports) among thirty thousand of the
   kind a phone fills up with.

   ```sh
   sudo mkdir -p /storage/emulated/0 && sudo chown "$USER" /storage/emulated/0
   python3 scripts/demo/make_storage.py /storage/emulated/0
   ```

   It has to be that folder, which on a computer is a folder like any
   other: it is where Android has the storage of a phone, the app calls
   what is in it "Internal storage", and it hands out only files from
   there. Needs `python-docx`, `python-pptx`, `openpyxl`, `reportlab` and
   `Pillow`, and LibreOffice for the one file in the OpenDocument format.

2. **The pictures.** The test `DemoShots` starts the app, lets it at the
   storage, waits for it to be read, and then types and touches its way
   through the video, with a picture after every letter and every touch.

   ```sh
   ./gradlew testDebugUnitTest --tests '*DemoShots*' -Panything.demo=build/demo/pictures
   ```

   Needs what the tests need (see *Building* in the README; not the NDK)
   and Tesseract with English (`tesseract-ocr`). It takes about two
   minutes, most of them for reading the storage. Without
   `-Panything.demo` the test is not among the tests. Beside the pictures
   it writes `pictures.json`: which picture is which, the colours at the
   top and the bottom of each, and where on the screen the things are that
   the video touches or puts a frame around.

   Two results of the search for "invoice" are deleted on the way, into
   the bin of the app, and taken back; a storage that a run was stopped in
   may have them in `.AnythingBin`, and is best made anew.

3. **The video.** `video/video.html` is the video as a page: where
   everything is at which moment. `video/render.js` opens it in a browser,
   photographs it thirty times for every second and keeps the pictures in
   a master that loses nothing. From that, `ffmpeg` makes the video and
   `video/webp.py` the moving picture.

   ```sh
   node scripts/demo/video/render.js --pictures build/demo/pictures --out docs
   ```

   Needs Node with Playwright and its Chromium, the fonts Inter and Inter
   Display, `ffmpeg` with libx264, and Python with Pillow. With
   `--at 12.5,30` it writes pictures of those seconds instead, for looking
   at a change, and says when the scenes begin; with `--master film.mkv`
   it keeps the master, and uses one that is there, for trying other
   settings without photographing again (`--crf`, `--webpwidth`,
   `--webpquality`, `--webpfps`).

What the video says and when is at the top of the script in
`video/video.html`: the times of the scenes (`S`), what is typed and
touched (`typed`, `tap`, `hold`), where the camera looks (`camera`), the
words beside the phone (`captions`) and the frames around things
(`marks`). A scene that is to show something else needs its pictures
first: `film()` in `DemoShots.kt` is the same story, told to the app. The
icon is `video/logo.svg`, the drawing that the app's icon was made from.
