//! Documents are read in a process of their own (`src/worker.rs`): the
//! real one, as it is packed into the app.
#![cfg(unix)]

use std::env::consts::{DLL_PREFIX, DLL_SUFFIX};
use std::fs;
use std::os::unix::fs::{symlink, PermissionsExt};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, OnceLock};

use anything_android::session::{Request, Session};
use anything_core::engine::Recognition;
use anything_core::ocr::{FoundWord, GrayPicture, HostRecognizer, Recognizer};

/// Copies a program that is to be run.
///
/// Another process does it: a test that starts a program at the same moment
/// hands every open file on to it for an instant, and what is still open for
/// writing somewhere cannot be run ("Text file busy").
fn copy_program(from: &Path, to: &Path) {
    let copied = Command::new("cp").arg(from).arg(to).status().unwrap();
    assert!(copied.success());
}

/// The worker with the engine's library next to it, as they are in the app.
/// (Cargo leaves the library of a test build where it was made.)
fn worker() -> &'static Path {
    static PACKED: OnceLock<PathBuf> = OnceLock::new();
    PACKED.get_or_init(|| {
        let program = Path::new(env!("CARGO_BIN_EXE_anything-worker"));
        let library = format!("{DLL_PREFIX}anything_android{DLL_SUFFIX}");
        let mut newest = None;
        let mut folders = vec![program.parent().unwrap().to_path_buf()];
        while let Some(folder) = folders.pop() {
            for entry in fs::read_dir(folder).unwrap().flatten() {
                let kind = entry.file_type().unwrap();
                if kind.is_dir() {
                    folders.push(entry.path());
                } else if kind.is_file() && entry.file_name() == *library {
                    let built = entry.metadata().unwrap().modified().unwrap();
                    newest = newest.max(Some((built, entry.path())));
                }
            }
        }
        let (_, built) = newest.expect("cargo builds the library for these tests");
        let packed = Path::new(env!("CARGO_TARGET_TMPDIR")).join("packed");
        let _ = fs::remove_dir_all(&packed);
        fs::create_dir_all(&packed).unwrap();
        symlink(built, packed.join(library)).unwrap();
        let exe = packed.join("worker");
        copy_program(program, &exe);
        exe
    })
}

/// A PDF with a line of text on each page, in a font it does not bring
/// along.
fn pdf(pages: &[&str]) -> Vec<u8> {
    let kids: Vec<String> = (0..pages.len())
        .map(|page| format!("{} 0 R", 4 + page * 2))
        .collect();
    let mut objects = vec![
        "<< /Type /Catalog /Pages 2 0 R >>".to_string(),
        format!(
            "<< /Type /Pages /Kids [{}] /Count {} >>",
            kids.join(" "),
            pages.len()
        ),
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"
            .to_string(),
    ];
    for (page, text) in pages.iter().enumerate() {
        objects.push(format!(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 400 200] /Contents {} 0 R \
             /Resources << /Font << /F1 3 0 R >> >> >>",
            5 + page * 2
        ));
        let stream = format!("BT /F1 24 Tf 40 100 Td ({text}) Tj ET");
        objects.push(format!(
            "<< /Length {} >>\nstream\n{stream}\nendstream",
            stream.len()
        ));
    }
    let mut out = String::from("%PDF-1.4\n");
    let mut offsets = Vec::new();
    for (number, object) in objects.iter().enumerate() {
        offsets.push(out.len());
        out.push_str(&format!("{} 0 obj\n{object}\nendobj\n", number + 1));
    }
    let xref = out.len();
    out.push_str(&format!(
        "xref\n0 {}\n0000000000 65535 f \n",
        objects.len() + 1
    ));
    for offset in offsets {
        out.push_str(&format!("{offset:010} 00000 n \n"));
    }
    out.push_str(&format!(
        "trailer\n<< /Size {} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n",
        objects.len() + 1
    ));
    out.into_bytes()
}

/// A folder with two documents, a text and a picture.
fn documents() -> tempfile::TempDir {
    let dir = tempfile::tempdir().unwrap();
    let docs = dir.path().join("docs");
    fs::create_dir(&docs).unwrap();
    fs::write(
        docs.join("river.pdf"),
        pdf(&["The otter ledger", "No other Otter was seen"]),
    )
    .unwrap();
    fs::write(docs.join("harbour.pdf"), pdf(&["A quiet harbour"])).unwrap();
    fs::write(docs.join("plain.txt"), "an otter in plain text").unwrap();
    // Not compressed: a picture of a few bytes is taken for an icon and not
    // read.
    let (width, height) = (400u32, 120u32);
    let picture = bmp(width, height);
    let path = docs.join("sign.bmp");
    fs::write(&path, picture).unwrap();
    // What was written just now may still be written: it would wait.
    let long_ago = std::time::SystemTime::now() - std::time::Duration::from_secs(3 * 86_400);
    fs::File::options()
        .write(true)
        .open(&path)
        .unwrap()
        .set_modified(long_ago)
        .unwrap();
    dir
}

/// A white picture.
fn bmp(width: u32, height: u32) -> Vec<u8> {
    let row = (width * 3).div_ceil(4) * 4;
    let size = 54 + row * height;
    let mut out = b"BM".to_vec();
    for number in [size, 0, 54, 40, width, height] {
        out.extend_from_slice(&number.to_le_bytes());
    }
    out.extend_from_slice(&1u16.to_le_bytes());
    out.extend_from_slice(&24u16.to_le_bytes());
    for number in [0, row * height, 2835, 2835, 0, 0] {
        out.extend_from_slice(&u32::to_le_bytes(number));
    }
    out.resize(size as usize, 255);
    out
}

/// A worker that is this script around the real one, whose path is `$1`.
fn script(dir: &Path, script: &str) -> PathBuf {
    let text = dir.join("worker.txt");
    fs::write(
        &text,
        format!(
            "#!/bin/sh\nset -- '{}' '{}'\n{script}\n",
            worker().display(),
            dir.display()
        ),
    )
    .unwrap();
    let exe = dir.join("worker.sh");
    copy_program(&text, &exe);
    fs::set_permissions(&exe, fs::Permissions::from_mode(0o755)).unwrap();
    exe
}

fn open(dir: &Path, recognition: Recognition, worker: Option<&Path>) -> Session {
    let session = Session::open_with(&dir.join("data"), recognition, worker).unwrap();
    session
        .add_root(dir.join("docs").to_str().unwrap(), true)
        .unwrap();
    assert!(session.wait_idle(120_000), "reading takes too long");
    session
}

fn found(session: &Session, text: &str) -> Vec<String> {
    let request = Request {
        text: text.into(),
        sort: "name".into(),
        ..Request::default()
    };
    session
        .search(&request, 0, 50)
        .unwrap()
        .unwrap()
        .results
        .into_iter()
        .map(|row| row.name)
        .collect()
}

/// Reads "wombat" in every picture.
struct Reads(AtomicUsize);

impl HostRecognizer for Reads {
    fn recognize(
        &self,
        picture: GrayPicture<'_>,
        _languages: &[String],
    ) -> Result<Vec<Vec<FoundWord>>, String> {
        assert_eq!((picture.width, picture.height), (400, 120));
        self.0.fetch_add(1, Ordering::Relaxed);
        Ok(vec![vec![FoundWord {
            text: "wombat".into(),
            left: 100.0,
            top: 30.0,
            width: 200.0,
            height: 60.0,
        }]])
    }
}

#[test]
fn documents_are_read_in_a_process_of_their_own() {
    let dir = documents();
    // The script writes down each time it is started.
    let worker = script(dir.path(), "echo x >> \"$2/starts\"; exec \"$1\"");
    let reads = Arc::new(Reads(AtomicUsize::new(0)));
    let recognizer = Recognizer::hosted("Stand-in", vec!["Latin".into()], reads.clone());
    let session = open(dir.path(), Recognition::With(recognizer), Some(&worker));
    assert!(session.status().reads_apart);
    assert_eq!(found(&session, "otter"), ["plain.txt", "river.pdf"]);
    assert_eq!(found(&session, "harbour"), ["harbour.pdf"]);
    // The picture was decoded there, and its words were read here.
    assert_eq!(found(&session, "wombat"), ["sign.bmp"]);
    assert_eq!(reads.0.load(Ordering::Relaxed), 1);
    let starts = fs::read_to_string(dir.path().join("starts")).unwrap();
    assert!(
        starts.lines().count() >= 2,
        "one that was tried, and one that reads"
    );
}

#[test]
fn a_document_that_breaks_the_program_that_reads_it_breaks_nothing_else() {
    let dir = documents();
    // Answers when it is tried, and breaks over whatever it is given then.
    let worker = script(
        dir.path(),
        "if [ -e \"$2/tried\" ]; then kill -SEGV $$; fi; : > \"$2/tried\"; exec \"$1\"",
    );
    let session = open(dir.path(), Recognition::Off, Some(&worker));
    let status = session.status();
    assert!(status.reads_apart);
    assert_eq!(status.content_failed, 2, "the two documents");
    assert_eq!(found(&session, "otter"), ["plain.txt"]);
    // By their names they are found all the same.
    assert_eq!(found(&session, "harbour"), ["harbour.pdf"]);
    let id = session
        .search(
            &Request {
                text: "harbour".into(),
                ..Request::default()
            },
            0,
            1,
        )
        .unwrap()
        .unwrap()
        .results[0]
        .id;
    let error = session
        .draw_page(id, 0, (400, 400))
        .err()
        .expect("no picture of it");
    assert!(
        error.0.starts_with("harbour.pdf cannot be shown"),
        "{error}"
    );
}

#[test]
fn where_the_program_does_not_run_documents_are_read_all_the_same() {
    let dir = documents();
    let not_there = dir.path().join("not there");
    let session = open(dir.path(), Recognition::Off, Some(&not_there));
    assert!(!session.status().reads_apart);
    assert_eq!(found(&session, "otter"), ["plain.txt", "river.pdf"]);
}

#[test]
fn a_page_is_drawn_with_its_matches() {
    let dir = documents();
    let reads = Arc::new(Reads(AtomicUsize::new(0)));
    let recognizer = Recognizer::hosted("Stand-in", vec!["Latin".into()], reads);
    let session = open(dir.path(), Recognition::With(recognizer), Some(worker()));
    assert!(session.status().reads_apart);
    let ask = |text: &str| {
        let page = session
            .search(
                &Request {
                    text: text.into(),
                    sort: "name".into(),
                    ..Request::default()
                },
                0,
                50,
            )
            .unwrap()
            .unwrap();
        page.results
    };
    let results = ask("otter");
    let paged: Vec<(&str, bool)> = results.iter().map(|r| (r.name.as_str(), r.paged)).collect();
    assert_eq!(paged, [("plain.txt", false), ("river.pdf", true)]);

    let id = results[1].id;
    let first = session.draw_page(id, 0, (800, 3200)).unwrap();
    assert_eq!(
        (first.row.pages, first.row.width, first.row.height),
        (2, 800, 400)
    );
    assert_eq!(first.rgba.len(), 800 * 400 * 4);
    assert!(first
        .rgba
        .as_chunks::<4>()
        .0
        .iter()
        .all(|pixel| pixel[3] == 255));
    // One match on each page, each with a place on its page.
    assert_eq!(first.row.match_pages, [0, 1]);
    assert_eq!(first.row.matches, [(0, 0)]);
    assert_eq!(first.row.spots.len(), 1);
    let [left, top, width, height] = first.row.spots[0][0].map(u32::from);
    // There is ink where the word is, and it is not the whole page.
    let units = anything_core::ocr::UNITS;
    let ink = |left: u32, top: u32, right: u32, bottom: u32| {
        (top * 400 / units..bottom * 400 / units)
            .flat_map(|y| (left * 800 / units..right * 800 / units).map(move |x| (y * 800 + x) * 4))
            .filter(|&at| first.rgba[at as usize] < 128)
            .count()
    };
    assert!(
        ink(left, top, left + width, top + height) > 20,
        "the word is drawn"
    );
    assert_eq!(
        ink(0, 0, units, units / 8),
        0,
        "nothing at the top of the page"
    );

    let second = session.draw_page(id, 1, (800, 3200)).unwrap();
    assert_eq!(second.row.matches, [(1, 0)]);
    let beyond = session.draw_page(id, 2, (800, 3200)).map(|_| ());
    assert_eq!(
        beyond.unwrap_err().0,
        "river.pdf cannot be shown: there is no page 3"
    );

    // Another search, other matches.
    assert_eq!(ask("ledger").len(), 1);
    let first = session.draw_page(id, 0, (800, 3200)).unwrap();
    assert_eq!(first.row.match_pages, [0]);
    assert!(first.row.spots[0][0][0] > left as u16);

    // A picture is a page as well, and the words that were read in it are
    // marked where they are.
    let sign = &ask("wombat")[0];
    assert!(sign.paged);
    let drawn = session.draw_page(sign.id, 0, (200, 800)).unwrap();
    assert_eq!(
        (drawn.row.pages, drawn.row.width, drawn.row.height),
        (1, 200, 60)
    );
    assert_eq!(drawn.row.matches, [(0, 0)]);
    let [left, _, width, _] = drawn.row.spots[0][0].map(u32::from);
    assert!((left * 400 / units).abs_diff(100) < 3 && (width * 400 / units).abs_diff(200) < 5);
}
