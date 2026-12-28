# fontdb, with the fonts of Android

[fontdb](https://github.com/RazrFalcon/fontdb) 0.24.0 by Yevhenii Reizner
(MIT, see `LICENSE`) finds the fonts of a system. The part of the engine that
draws the pages of a PDF asks it for the fonts that the document counts on
being there and does not bring along: Helvetica, Times, Courier.

As published it knows the folders of Windows, macOS and Linux and none for
Android, so there such a page would be drawn without its text. This copy adds
`/system/fonts`, and the fonts of Android that stand in for those names
(`use_android_fonts` in `src/lib.rs`). Nothing else is changed; examples and
tests are left out.

It takes the place of the published crate through `[patch.crates-io]` in
`../Cargo.toml`. When a published version knows Android, it can go.
