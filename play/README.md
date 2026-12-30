# Onto Google Play

What it takes to have the app on Google Play, in the order the Play Console
asks for it, with what to answer for this app. The Console changes its
pages and their names now and then; what it asks for stays much the same.

In this folder:

- `icon.png`, the icon of the listing (512 × 512), and `feature.png`, the
  banner above it (1024 × 500). Both are made from the drawing of the icon
  by `node play/graphics.js`.
- this page.

The privacy policy that Play wants a link to is [`PRIVACY.md`](../PRIVACY.md).

## 1. The bundle

Play takes the app bundle, `anything-<version>.aab`, which the *Release*
workflow attaches to every GitHub release (see
[Releasing](../README.md#releasing)). Play takes each version number only
once: a bundle that was uploaded cannot be replaced by another of the same
version, so upload the one you mean.

## 2. The app in the Console

*Create app*: the name `Anything`, default language English, an app (not a
game), free. A free app cannot be given a price later.

## 3. Who signs

The first time a bundle is uploaded, the Console asks who keeps the key
that users' copies are signed with (*App integrity*, *Play app signing*).

- **Google makes and keeps the key** (what the Console proposes). The key
  in the secrets of the repository is then only the *upload key*: it proves
  that a bundle is yours, and can be replaced if it is lost. The APKs of
  the GitHub releases and the app from Play are then signed by different
  keys: a phone that has one cannot update to the other without
  uninstalling first, which costs the index and nothing else.
- **Your own key**, the one of the GitHub releases (*Use a different key*,
  *Export and upload a key from Java keystore*): both are then the same
  app to a phone. The Console says how the key is wrapped for the upload.
  This can only be chosen now, before the first release.

## 4. What the app is (*App content*)

| The Console asks | For this app |
|---|---|
| Privacy policy | `https://github.com/prash-p/anything-android/blob/main/PRIVACY.md`. Play wants the policy to name the developer as the listing does: put your developer name into its first paragraph. In the app, its first screen says what the policy says. |
| App access | All of it works without an account or anything else. |
| Ads | None. |
| Content rating | The questionnaire for a utility; every question about content: no. |
| Target audience | 13 and over (or 18 and over). Not made for children. |
| Data safety | No data is collected and none is shared. What an app reads and keeps on the device, and never sends, is not collected in Play's sense; and this app has no permission to use the network. |
| Advertising ID | Not used. |
| News, health, finance, government | None of them. |

Two declarations take a reviewer, and are where an app like this one is
held up if it is held up at all. Each wants a short video of the app doing
what is declared (a recording of the phone's screen, as an unlisted video
on YouTube).

**All files access** (`MANAGE_EXTERNAL_STORAGE`). Play allows it only for a
few kinds of app, and searching the files of the device is one of them.

- What it is for: on-device file search. It is the whole of the app: every
  file of the shared storage is found by its name and by its text, as the
  user types.
- Why the more private ways will not do:

  > Anything is a search tool for all files of the device: documents in
  > any folder, of any app, by their names and by the text inside them.
  > MediaStore lists media and not documents of other apps, and gives no
  > file to read the text of. With the Storage Access Framework the user
  > would have to choose every folder by hand, cannot choose the top of the
  > storage or the Download folder at all, and going through tens of
  > thousands of files with it is many times slower; nor does it say when
  > a file changes, which is what keeps the index current. The app reads files
  > only on the device, has no permission to use the network, and the user
  > chooses which folders are indexed.

- The video: start the app for the first time, allow access, type, and open
  a result that was found by its text.

**Foreground service**, of the kind *data sync*. The app has one,
`IndexingService`, for the first reading of a phone, which takes longer
than anybody looks at it.

- Choose what the Console offers for work on the device itself (*local
  processing*; if nothing fits, *other*), and say:

  > When the user allows access to files, the app reads the storage once to
  > build its search index. On a full phone this takes minutes. The service
  > lets that finish when the user leaves the app, with a notification that
  > shows how far it is, and stops as soon as it is done. Stopped halfway,
  > searches would miss files without saying so.

- The video: allow access on a phone with many files, leave the app, and
  show the notification counting.

## 5. The listing (*Store listing*)

- **Name** (30 characters): `Anything: fast file search`
- **Short description** (80 characters):

  ```
  Find any file as you type: by its name or by the text inside it. Fully offline.
  ```

- **Full description** (4000 characters):

  ```
  Anything finds any file on your phone the moment you start typing, by its name or by the text inside it.

  • Results as you type. Every keystroke searches all names and the text of all files.
  • Names and contents together. PDF, Word, Excel, PowerPoint, OpenDocument, RTF, e-books, web pages, plain text and source code. A result found by its text shows where the words are.
  • Reads the text in pictures. Photos, screenshots and scanned PDFs are found by the words in them (Latin script), recognised on the phone itself.
  • Forgives typing mistakes. "recieve" finds "receive".
  • One touch for a kind of file: documents, images, audio, video, archives, folders, and filters of your own.
  • A search language for when you need it: "annual report", budget | forecast, -draft, *.pdf, ext:, type:, size:>10mb, modified:7d, in:camera, regex:
  • Pages as they look. PDFs, scans and pictures are shown in the app with the words of your search marked on them.
  • Open, share, rename, move and delete what you found. Deleted files go to a bin and can be put back for 30 days.
  • You say what is indexed: add folders, leave folders or names out.

  Private by construction. Anything has no permission to use the internet. Nothing you search for and nothing in your files leaves the phone. No account, no ads, no tracking.

  Anything asks for access to all files, because finding all files is what it does. The index is kept on the phone and is gone when the app is uninstalled.

  Free and open source: github.com/prash-p/anything-android
  The same search engine as Anything for Windows, macOS and Linux.
  ```

- **Icon** and **feature graphic**: `icon.png` and `feature.png` of this
  folder.
- **Phone screenshots**: at least two, up to eight, taken on a phone
  (power and volume down together). Search results with the matches
  marked, a page with its matches, the filters, and the same by night do
  well.
- **Category** *Tools*, and an e-mail address, which the listing shows to
  everybody.

## 6. Testers first, then everybody

1. **Internal testing.** Upload the bundle, put yourself on the list of
   testers and install the app from the link the Console gives. This needs
   no review and is the way to see that what Play hands out works. A copy
   of the app that is on the phone from elsewhere has to be uninstalled
   first if Google keeps the signing key (see 3).
2. **Closed testing.** A developer account of a person (not of an
   organisation) that was made after 13 November 2023 may only go on from
   here when at least 12 testers have been in a closed test for 14 days
   without a break. They join with the link the Console gives and their
   Google accounts. The closed test is reviewed, and with it the
   declarations of 4.
3. **Production.** After the 14 days, *Apply for production* on the
   dashboard asks a few questions about the test. With the answer, make a
   release on the production track from the same bundle, choose the
   countries, and send it for review.

## 7. Every release after that

As before (see [Releasing](../README.md#releasing)): say the version, tag
it, and upload the new `.aab` to the track. The number Play compares
versions by follows from the version and only ever grows.
