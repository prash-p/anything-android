//! The bin: where the app puts what is deleted, until it is put back or
//! deleted for good.
//!
//! Android has a bin for photos and films (from version 11 on) and none
//! for any other file, and none for folders. So the app keeps one of its
//! own, on each volume, for what is deleted there: putting something into
//! it is a renaming, which is over at once however large the file is and
//! needs no room.
//!
//! ```text
//! <volume>/.AnythingBin/files/letter.txt        the file, or a whole folder
//! <volume>/.AnythingBin/info/letter.txt.json    where it was, and since when it is here
//! <volume>/.AnythingBin/.nomedia                nothing in here is for the gallery
//! ```
//!
//! Each thing has a note of its own, so nothing that goes wrong with one
//! has to do with the others. The note is written before the file goes:
//! at no moment is there a file in the bin of which nobody knows where it
//! was. (Should its note be lost all the same, the file is listed, can be
//! put back at the top of its volume, and does not run out.)

use std::io;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

use anything_core::moving::{free_name, outermost};
use anything_core::table::{join_path, split_path};
use serde::{Deserialize, Serialize};

/// The folder of the bin on a volume. Hidden, as its name begins with a dot.
pub const FOLDER: &str = ".AnythingBin";
/// How long something stays in the bin.
pub const DAYS: i64 = 30;
/// Names longer than this are cut for the bin (the note knows the whole
/// one): with a number and `.json` behind them they would not be names any
/// more. In bytes, of which a name may have 255.
const LONGEST_NAME: usize = 200;

/// What is written down of something in the bin.
#[derive(Debug, Serialize, Deserialize)]
struct Note {
    /// Where it was.
    path: String,
    /// When it was deleted, in seconds since 1970.
    deleted: i64,
}

/// Something in the bin.
#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Item {
    /// Which one it is: its path in the bin.
    pub id: String,
    /// What it was called.
    pub name: String,
    /// The folder it was in.
    pub dir: String,
    pub is_dir: bool,
    /// Of a file. How large a folder is would take a while to find out.
    pub size: u64,
    /// In seconds since 1970; `None` when its note is lost.
    pub deleted: Option<i64>,
}

/// What became of files that were to be deleted, or put back.
#[derive(Debug, Default, PartialEq, Eq, Serialize)]
pub struct Outcome {
    /// Where each was, and where it is now. The second of what was deleted
    /// is its [`Item::id`].
    pub done: Vec<(String, String)>,
    /// How many are where they were, and why the first of them is.
    pub failed: usize,
    pub reason: Option<String>,
}

impl Outcome {
    fn fail(&mut self, reason: String) {
        self.failed += 1;
        self.reason.get_or_insert(reason);
    }

    /// Every path that something has gone from.
    pub fn from(&self) -> Vec<String> {
        self.done.iter().map(|(from, _)| from.clone()).collect()
    }

    /// Every path that something has come to.
    pub fn to(&self) -> Vec<String> {
        self.done.iter().map(|(_, to)| to.clone()).collect()
    }
}

/// The bins of these volumes.
pub struct Bin {
    volumes: Vec<String>,
}

fn now() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |since| since.as_secs() as i64)
}

impl Bin {
    /// `volumes` are the places files can be in: the storage of the device
    /// and the memory cards.
    pub fn new(volumes: &[String]) -> Bin {
        Bin {
            volumes: volumes
                .iter()
                .map(|volume| volume.trim_end_matches('/').to_string())
                .filter(|volume| !volume.is_empty())
                .collect(),
        }
    }

    /// The folders of the bins, whether they are there yet or not.
    pub fn folders(&self) -> impl Iterator<Item = String> + '_ {
        self.volumes.iter().map(|volume| join_path(volume, FOLDER))
    }

    /// The folder of the bin for a file at `path`: that of the volume the
    /// file is on.
    fn folder_for(&self, path: &str) -> Option<String> {
        self.volumes
            .iter()
            .filter(|volume| {
                Path::new(path).starts_with(volume) && Path::new(path) != Path::new(volume)
            })
            .max_by_key(|volume| volume.len())
            .map(|volume| join_path(volume, FOLDER))
    }

    /// Put files and folders into the bin.
    pub fn put(&self, paths: &[String]) -> Outcome {
        let mut outcome = Outcome::default();
        // A folder takes along what is in it.
        for path in outermost(paths) {
            match self.put_one(path) {
                Ok(id) => outcome.done.push((path.clone(), id)),
                Err(reason) => outcome.fail(reason),
            }
        }
        outcome
    }

    fn put_one(&self, path: &str) -> Result<String, String> {
        let (_, name) = split_path(path).ok_or_else(|| format!("{path} cannot be deleted"))?;
        let no = |e: io::Error| match e.kind() {
            io::ErrorKind::NotFound => format!("{name} no longer exists"),
            io::ErrorKind::PermissionDenied => {
                format!("{name} could not be put into the bin: Android does not allow it")
            }
            _ => format!("{name} could not be put into the bin: {e}"),
        };
        let bin = self.folder_for(path).ok_or_else(|| {
            format!("{name} could not be put into the bin: there is none where it is")
        })?;
        if Path::new(path).starts_with(&bin) || Path::new(&bin).starts_with(path) {
            return Err(format!("{name} belongs to the bin"));
        }
        let is_dir = std::fs::symlink_metadata(path).map_err(no)?.is_dir();
        let files = join_path(&bin, "files");
        std::fs::create_dir_all(&files).map_err(no)?;
        std::fs::create_dir_all(join_path(&bin, "info")).map_err(no)?;
        let _ = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(join_path(&bin, ".nomedia"));

        let short = shortened(name, is_dir);
        let mut id = join_path(&files, &short);
        if std::fs::symlink_metadata(&id).is_ok() {
            id = free_name(&files, &short, is_dir);
        }
        let note = Note {
            path: path.to_string(),
            deleted: now(),
        };
        let note_file = note_of(&id).expect("a path in the bin");
        std::fs::write(
            &note_file,
            serde_json::to_vec(&note).map_err(|e| no(io::Error::other(e)))?,
        )
        .map_err(no)?;
        if let Err(e) = std::fs::rename(path, &id) {
            let _ = std::fs::remove_file(&note_file);
            return Err(no(e));
        }
        Ok(id)
    }

    /// What is in the bins, what was deleted last first.
    pub fn list(&self) -> Vec<Item> {
        let mut items = Vec::new();
        for folder in self.folders() {
            let Ok(entries) = std::fs::read_dir(join_path(&folder, "files")) else {
                continue;
            };
            for entry in entries.flatten() {
                let Some(id) = entry.path().to_str().map(str::to_string) else {
                    continue;
                };
                items.extend(self.item(&id));
            }
        }
        items.sort_by(|a, b| b.deleted.cmp(&a.deleted).then_with(|| a.name.cmp(&b.name)));
        items
    }

    fn item(&self, id: &str) -> Option<Item> {
        let bin = self.bin_of(id)?;
        let meta = std::fs::symlink_metadata(id).ok()?;
        let note = note_of(id)
            .and_then(|note| std::fs::read(note).ok())
            .and_then(|note| serde_json::from_slice::<Note>(&note).ok());
        let deleted = note.as_ref().map(|note| note.deleted);
        // Without a note: to the top of the volume, under the name it has.
        let path = note.map_or_else(
            || {
                let (volume, _) = split_path(&bin).unwrap_or(("/", ""));
                let (_, name) = split_path(id).unwrap_or(("", id));
                join_path(volume, name)
            },
            |note| note.path,
        );
        let (dir, name) = split_path(&path)?;
        Some(Item {
            id: id.to_string(),
            name: name.to_string(),
            dir: dir.to_string(),
            is_dir: meta.is_dir(),
            size: if meta.is_dir() { 0 } else { meta.len() },
            deleted,
        })
    }

    /// The folder of the bin that `id` is something in. `None` for any
    /// other path: whatever the caller says, nothing but what is in a bin
    /// is ever deleted for good.
    fn bin_of(&self, id: &str) -> Option<String> {
        let (files, name) = split_path(id)?;
        if name == "." || name == ".." {
            return None;
        }
        self.folders()
            .find(|folder| Path::new(files) == Path::new(&join_path(folder, "files")))
    }

    /// Put things back to where they were. A folder that is gone is made
    /// again; where something else has the name by now, both are kept, and
    /// the one that comes back gets a number.
    pub fn restore(&self, ids: &[String]) -> Outcome {
        let mut outcome = Outcome::default();
        for id in ids {
            match self.restore_one(id, true) {
                Ok(path) => outcome.done.push((id.clone(), path)),
                Err(reason) => outcome.fail(reason),
            }
        }
        outcome
    }

    fn restore_one(&self, id: &str, renamed: bool) -> Result<String, String> {
        let item = self
            .item(id)
            .ok_or_else(|| "It is no longer in the bin".to_string())?;
        let no = |e: io::Error| format!("{} could not be put back: {e}", item.name);
        let mut path = join_path(&item.dir, &item.name);
        if std::fs::symlink_metadata(&path).is_ok() {
            if !renamed {
                return Err(format!("Something else is called {} by now", item.name));
            }
            path = free_name(&item.dir, &item.name, item.is_dir);
        }
        std::fs::create_dir_all(&item.dir).map_err(no)?;
        std::fs::rename(id, &path).map_err(no)?;
        forget_note(id);
        Ok(path)
    }

    /// Bring back what was put into the bin from these paths last, to
    /// exactly there. Returns those that are back. For taking back a move
    /// that something had made room for (see `anything_core::moving`).
    pub fn bring_back(&self, paths: &[String]) -> Vec<String> {
        // The last that was deleted comes first.
        let items = self.list();
        paths
            .iter()
            .filter(|path| {
                items
                    .iter()
                    .find(|item| Path::new(&join_path(&item.dir, &item.name)) == Path::new(path))
                    .is_some_and(|item| match self.restore_one(&item.id, false) {
                        Ok(_) => true,
                        Err(reason) => {
                            log::warn!("{reason}");
                            false
                        }
                    })
            })
            .cloned()
            .collect()
    }

    /// Delete things in the bin for good. Returns how many could not be.
    pub fn delete(&self, ids: &[String]) -> usize {
        ids.iter().filter(|id| !self.delete_one(id)).count()
    }

    fn delete_one(&self, id: &str) -> bool {
        if self.bin_of(id).is_none() {
            return false;
        }
        let gone = match std::fs::symlink_metadata(id) {
            Ok(meta) if meta.is_dir() => std::fs::remove_dir_all(id),
            Ok(_) => std::fs::remove_file(id),
            Err(e) => Err(e),
        };
        match gone {
            Err(e) if e.kind() != io::ErrorKind::NotFound => {
                log::warn!("cannot delete {id}: {e}");
                false
            }
            _ => {
                forget_note(id);
                true
            }
        }
    }

    /// Delete for good what has been in the bin for longer than [`DAYS`].
    /// Returns how many that were.
    pub fn expire(&self) -> usize {
        self.expire_at(now())
    }

    fn expire_at(&self, now: i64) -> usize {
        self.list()
            .iter()
            .filter(|item| {
                item.deleted
                    .is_some_and(|deleted| now - deleted > DAYS * 86_400)
            })
            .filter(|item| self.delete_one(&item.id))
            .count()
    }
}

/// The note of what is at `id`.
fn note_of(id: &str) -> Option<PathBuf> {
    let (files, name) = split_path(id)?;
    let (bin, _) = split_path(files)?;
    Some(PathBuf::from(join_path(
        &join_path(bin, "info"),
        &format!("{name}.json"),
    )))
}

fn forget_note(id: &str) {
    if let Some(note) = note_of(id) {
        let _ = std::fs::remove_file(note);
    }
}

/// A name that leaves room for what the bin puts behind it, with the
/// extension it had.
fn shortened(name: &str, is_dir: bool) -> String {
    if name.len() <= LONGEST_NAME {
        return name.to_string();
    }
    let extension = match name.rfind('.') {
        Some(dot) if !is_dir && name.len() - dot <= 20 => &name[dot..],
        _ => "",
    };
    let mut end = LONGEST_NAME - extension.len();
    while !name.is_char_boundary(end) {
        end -= 1;
    }
    format!("{}{extension}", &name[..end])
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;

    struct Place {
        dir: tempfile::TempDir,
        bin: Bin,
    }

    impl Place {
        fn new() -> Place {
            let dir = tempfile::tempdir().unwrap();
            let volumes: Vec<String> = ["phone", "card"]
                .iter()
                .map(|name| {
                    let volume = dir.path().join(name);
                    fs::create_dir(&volume).unwrap();
                    volume.to_str().unwrap().to_string()
                })
                .collect();
            let bin = Bin::new(&volumes);
            Place { dir, bin }
        }

        fn path(&self, inside: &str) -> String {
            self.dir.path().join(inside).to_str().unwrap().to_string()
        }

        fn file(&self, inside: &str, text: &str) -> String {
            let path = self.path(inside);
            fs::create_dir_all(Path::new(&path).parent().unwrap()).unwrap();
            fs::write(&path, text).unwrap();
            path
        }

        fn text(&self, inside: &str) -> Option<String> {
            fs::read_to_string(self.path(inside)).ok()
        }
    }

    #[test]
    fn what_is_deleted_can_be_put_back() {
        let place = Place::new();
        let letter = place.file("phone/Documents/letter.txt", "dear all");
        place.file("card/trip/one.jpg", "1");
        place.file("card/trip/more/two.jpg", "2");
        let trip = place.path("card/trip");
        // What is in a folder goes with the folder.
        let inside = place.path("card/trip/one.jpg");
        let outcome = place.bin.put(&[letter.clone(), inside, trip.clone()]);
        assert_eq!((outcome.done.len(), outcome.failed), (2, 0));
        assert!(!Path::new(&letter).exists() && !Path::new(&trip).exists());
        // Each on the volume it was on.
        assert_eq!(
            place.text("phone/.AnythingBin/files/letter.txt").as_deref(),
            Some("dear all")
        );
        assert!(Path::new(&place.path("card/.AnythingBin/files/trip/more/two.jpg")).exists());
        assert!(Path::new(&place.path("card/.AnythingBin/.nomedia")).exists());

        let items = place.bin.list();
        assert_eq!(items.len(), 2);
        let item = items.iter().find(|item| item.name == "letter.txt").unwrap();
        assert_eq!(item.dir, place.path("phone/Documents"));
        assert_eq!((item.size, item.is_dir), (8, false));
        assert!(item
            .deleted
            .is_some_and(|deleted| (now() - deleted).abs() < 60));
        assert!(items.iter().any(|item| item.name == "trip" && item.is_dir));

        let ids: Vec<String> = outcome.done.iter().map(|(_, id)| id.clone()).collect();
        let back = place.bin.restore(&ids);
        assert_eq!(
            back.done
                .iter()
                .map(|(_, path)| path.as_str())
                .collect::<Vec<_>>(),
            [letter.as_str(), trip.as_str()]
        );
        assert_eq!(
            place.text("phone/Documents/letter.txt").as_deref(),
            Some("dear all")
        );
        assert_eq!(place.text("card/trip/more/two.jpg").as_deref(), Some("2"));
        assert!(place.bin.list().is_empty());
        assert_eq!(
            fs::read_dir(place.path("phone/.AnythingBin/info"))
                .unwrap()
                .count(),
            0
        );
    }

    #[test]
    fn nothing_is_written_over_in_the_bin_or_on_the_way_back() {
        let place = Place::new();
        for text in ["first", "second", "third"] {
            let path = place.file("phone/note.txt", text);
            assert_eq!(place.bin.put(&[path]).failed, 0);
        }
        let texts = |place: &Place| {
            let mut texts: Vec<String> = place
                .bin
                .list()
                .iter()
                .map(|item| fs::read_to_string(&item.id).unwrap())
                .collect();
            texts.sort();
            texts
        };
        assert_eq!(texts(&place), ["first", "second", "third"]);
        assert!(place.bin.list().iter().all(|item| item.name == "note.txt"));

        // The folder has a file of that name again, and then is gone.
        place.file("phone/note.txt", "newer");
        let first = place
            .bin
            .list()
            .into_iter()
            .find(|item| fs::read_to_string(&item.id).unwrap() == "first")
            .unwrap();
        let back = place.bin.restore(std::slice::from_ref(&first.id));
        assert_eq!(back.done[0].1, place.path("phone/note (2).txt"));
        assert_eq!(place.text("phone/note.txt").as_deref(), Some("newer"));
        assert_eq!(texts(&place), ["second", "third"]);
        // It is back, and not in the bin any more.
        assert_eq!(place.bin.restore(&[first.id]).failed, 1);

        let deep = place.file("phone/a/b/deep.txt", "deep");
        let id = place.bin.put(std::slice::from_ref(&deep)).done[0].1.clone();
        fs::remove_dir_all(place.path("phone/a")).unwrap();
        assert_eq!(place.bin.restore(&[id]).done[0].1, deep);
        assert_eq!(place.text("phone/a/b/deep.txt").as_deref(), Some("deep"));
    }

    #[test]
    fn only_what_is_in_the_bin_is_deleted_for_good() {
        let place = Place::new();
        let keep = place.file("phone/keep.txt", "keep");
        let gone = place.file("phone/gone.txt", "gone");
        let folder = place.file("phone/old/inside.txt", "gone too");
        let folder = split_path(&folder).unwrap().0.to_string();
        let put = place.bin.put(&[gone, folder]);
        let ids: Vec<String> = put.done.iter().map(|(_, id)| id.clone()).collect();

        let files = place.path("phone/.AnythingBin/files");
        for not_in_the_bin in [
            keep.clone(),
            place.path("phone"),
            files.clone(),
            format!("{files}/.."),
            format!("{files}/../../keep.txt"),
            format!("{files}/old/inside.txt"),
            String::new(),
        ] {
            assert_eq!(
                place.bin.delete(std::slice::from_ref(&not_in_the_bin)),
                1,
                "{not_in_the_bin}"
            );
        }
        assert_eq!(place.text("phone/keep.txt").as_deref(), Some("keep"));
        assert_eq!(place.bin.list().len(), 2);

        assert_eq!(place.bin.delete(&ids), 0);
        assert!(place.bin.list().is_empty());
        assert_eq!(fs::read_dir(&files).unwrap().count(), 0);
        // Gone already is as good.
        assert_eq!(place.bin.delete(&ids), 0);
    }

    #[test]
    fn what_cannot_go_into_the_bin_stays_where_it_is() {
        let place = Place::new();
        let elsewhere = place.file("elsewhere/file.txt", "x");
        let gone = place.path("phone/not there.txt");
        let volume = place.path("phone");
        let outcome = place.bin.put(&[elsewhere.clone(), gone]);
        assert_eq!((outcome.done.len(), outcome.failed), (0, 2));
        assert!(outcome
            .reason
            .unwrap()
            .starts_with("file.txt could not be put into the bin"));
        let outcome = place.bin.put(std::slice::from_ref(&volume));
        assert_eq!((outcome.done.len(), outcome.failed), (0, 1));
        assert!(Path::new(&elsewhere).exists() && Path::new(&volume).is_dir());

        // Nor does the bin go into itself.
        let put = place.bin.put(&[place.file("phone/a.txt", "a")]);
        for path in [&put.done[0].1, &place.path("phone/.AnythingBin")] {
            let outcome = place.bin.put(std::slice::from_ref(path));
            assert_eq!(outcome.failed, 1, "{path}");
        }
        assert_eq!(place.bin.list().len(), 1);
        // One that could not go leaves no note behind.
        assert_eq!(
            fs::read_dir(place.path("phone/.AnythingBin/info"))
                .unwrap()
                .count(),
            1
        );
    }

    #[test]
    fn after_a_month_it_is_gone() {
        let place = Place::new();
        let put = place.bin.put(&[
            place.file("phone/a.txt", "a"),
            place.file("card/b/c.txt", "c"),
        ]);
        assert_eq!(put.failed, 0);
        // Of one of them nobody knows since when it is there.
        let lost = place.file("phone/.AnythingBin/files/lost.txt", "lost");
        let now = now();
        assert_eq!(place.bin.expire_at(now + DAYS * 86_400 - 60), 0);
        assert_eq!(place.bin.list().len(), 3);
        // A clock that was wrong when it was deleted deletes nothing early.
        assert_eq!(place.bin.expire_at(now - 1_000_000), 0);
        assert_eq!(place.bin.expire_at(now + DAYS * 86_400 + 60), 2);
        let left = place.bin.list();
        assert_eq!(left.len(), 1);
        assert_eq!(
            (left[0].id.as_str(), left[0].deleted),
            (lost.as_str(), None)
        );
        assert_eq!(
            place.bin.restore(&[lost]).done[0].1,
            place.path("phone/lost.txt")
        );
    }

    #[test]
    fn long_names_are_kept_whole() {
        let place = Place::new();
        let name = format!("{}.txt", "ü".repeat(125));
        assert_eq!(name.len(), 254);
        let path = place.file(&format!("phone/{name}"), "long");
        let put = place.bin.put(std::slice::from_ref(&path));
        assert_eq!(put.reason, None);
        assert!(put.done[0].1.ends_with("ü.txt"));
        assert_eq!(place.bin.list()[0].name, name);
        assert_eq!(place.bin.restore(&[put.done[0].1.clone()]).done[0].1, path);
    }

    #[test]
    fn the_last_one_of_a_path_is_brought_back_to_it() {
        let place = Place::new();
        let path = place.file("phone/a.txt", "older");
        let older = place.bin.put(std::slice::from_ref(&path)).done[0].1.clone();
        // A second later, as far as the notes say.
        let note = note_of(&older).unwrap();
        let earlier = Note {
            path: path.clone(),
            deleted: now() - 10,
        };
        fs::write(note, serde_json::to_vec(&earlier).unwrap()).unwrap();
        place.file("phone/a.txt", "newer");
        place.bin.put(std::slice::from_ref(&path));

        let never = place.path("phone/never.txt");
        assert_eq!(
            place.bin.bring_back(&[never, path.clone()]),
            std::slice::from_ref(&path)
        );
        assert_eq!(place.text("phone/a.txt").as_deref(), Some("newer"));
        // Its place is taken now: the other one stays in the bin.
        assert!(place.bin.bring_back(&[path]).is_empty());
        assert_eq!(place.bin.list().len(), 1);
    }
}
