//! The engine as the app sees it: one [`Session`] for the life of the
//! process, asked with plain values and answered with JSON.
//!
//! Nothing here knows about Java. The functions of [`crate::jni`] are a
//! thin layer over this module, and the tests of this module run on any
//! computer.
//!
//! Positions in text (what to highlight in a name, in an excerpt, in a
//! preview) leave here counted in UTF-16 code units, which is how a string
//! of the JVM counts; the engine counts bytes of UTF-8.

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use anything_core::config::{Config, DataPaths};
use anything_core::engine::{
    Engine, EngineOptions, FileTables, OnlineFiles, Recognition, WatchStatus,
};
use anything_core::filetypes::{self, Category, ContentKind};
use anything_core::filters::{self, Filter};
use anything_core::moving::{self, Progress};
use anything_core::pageview::{current_spot, marks, PageViewer};
use anything_core::query::{SearchMode, SearchOptions};
use anything_core::search::{
    highlight_name, Preview, SearchError, SearchRequest, SearchResults, SortKey, HIT_CONTENT,
    HIT_NAME,
};
use anything_core::table::{ContentState, EntryInfo};
use anything_core::worker::WorkerClient;
use serde::{Deserialize, Serialize};

use crate::moves::{self, BackRow, MovedRow, Moving, PlanRow, StandRow};
use crate::trash::{self, Bin, Outcome};

/// Bytes of an excerpt shown under a result.
const SNIPPET_BYTES: usize = 220;
/// At most this many results are described in one answer.
const MAX_PAGE: usize = 500;
/// At most this many matches are marked in a preview.
const PREVIEW_MATCHES: usize = 2000;
/// As much of the text of a document is looked through for matches to mark
/// on its pages: that of some thousand pages.
const PAGED_TEXT_BYTES: usize = 8 << 20;
/// Larger files are not drawn.
const MAX_PAGED_BYTES: u64 = 1 << 30;

/// What can go wrong, in words for a person.
#[derive(Debug)]
pub struct ApiError(pub String);

impl std::fmt::Display for ApiError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for ApiError {}

fn failed(what: &str, error: impl std::fmt::Display) -> ApiError {
    ApiError(format!("{what}: {error}"))
}

/// A search as the app asks for it.
#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default)]
pub struct Request {
    /// What was typed.
    pub text: String,
    /// More of the search language that a result has to match as well
    /// (`type:image`, `ext:pdf;docx`): the chip that is selected.
    pub filter: String,
    /// `all`, `names` or `contents`.
    pub mode: String,
    pub match_case: bool,
    pub whole_word: bool,
    pub regex: bool,
    /// `relevance`, `name`, `path`, `size`, `modified` or `type`.
    pub sort: String,
    pub reverse: bool,
}

impl Request {
    fn to_core(&self) -> SearchRequest {
        SearchRequest {
            text: self.text.clone(),
            filter: self.filter.clone(),
            options: SearchOptions {
                mode: match self.mode.as_str() {
                    "names" => SearchMode::Names,
                    "contents" => SearchMode::Contents,
                    _ => SearchMode::All,
                },
                match_case: self.match_case,
                whole_word: self.whole_word,
                regex: self.regex,
                no_fuzzy: false,
                favor_used: true,
            },
            sort: match self.sort.as_str() {
                "name" => SortKey::Name,
                "path" => SortKey::Path,
                "size" => SortKey::Size,
                "modified" => SortKey::Modified,
                "type" => SortKey::Type,
                _ => SortKey::Relevance,
            },
            reverse: self.reverse,
        }
    }
}

/// A range of text to highlight, in UTF-16 code units: start and end.
type Range16 = [u32; 2];

#[derive(Debug, Serialize)]
pub struct Excerpt {
    pub text: String,
    pub highlights: Vec<Range16>,
}

#[derive(Debug, Serialize)]
pub struct ResultRow {
    pub id: u64,
    pub name: String,
    /// The folder the entry is in.
    pub dir: String,
    pub is_dir: bool,
    pub size: u64,
    /// Seconds since 1970.
    pub mtime: i64,
    /// `folder`, `document`, `pdf`, `image`, … (see [`category_name`]).
    pub category: &'static str,
    /// Found by its name or path.
    pub by_name: bool,
    /// Found by what is written in it.
    pub by_content: bool,
    pub name_highlights: Vec<Range16>,
    /// Where the words are in the text, for a result found there.
    pub excerpt: Option<Excerpt>,
    /// It can be shown as it looks: a PDF, or a picture that the engine
    /// can decode (see [`Session::draw_page`]).
    pub paged: bool,
}

#[derive(Debug, Serialize)]
pub struct CorrectionRow {
    pub typed: String,
    pub used: Vec<String>,
    /// Not misspelt: found inside other words.
    pub inside: bool,
}

/// Some of the results of a search, and what is to be said about all.
#[derive(Debug, Serialize)]
pub struct Page {
    /// All results of the search.
    pub total: usize,
    pub name_hits: usize,
    pub content_hits: usize,
    /// Microseconds the search took.
    pub elapsed_us: u64,
    pub warnings: Vec<String>,
    pub corrections: Vec<CorrectionRow>,
    /// The position of the first of `results` among all.
    pub offset: usize,
    pub results: Vec<ResultRow>,
}

/// "Did you mean …?": another spelling of the search that finds more.
#[derive(Debug, Serialize)]
pub struct SuggestionRow {
    /// The search with the doubtful words replaced, ready to be asked.
    pub text: String,
    pub corrections: Vec<CorrectionRow>,
    /// How many results that search finds.
    pub hits: usize,
}

#[derive(Debug, Serialize)]
pub struct StatusRow {
    pub busy: bool,
    pub scanning: Option<String>,
    pub scanned_entries: u64,
    pub entries: usize,
    pub folders: usize,
    pub content_pending: usize,
    pub content_indexed: usize,
    pub content_failed: usize,
    pub current_file: Option<String>,
    pub files_read: u64,
    /// `off`, `active` or `limited`.
    pub watch: &'static str,
    pub missing_roots: Vec<String>,
    pub last_checked: Option<i64>,
    pub index_bytes: u64,
    pub index_error: Option<String>,
    /// Documents are read in a process of their own, so that one that
    /// breaks the program that reads it does the app no harm.
    pub reads_apart: bool,
    /// Text recognition: the settings ask for it.
    pub ocr_enabled: bool,
    /// Who reads, for people: "ML Kit (Latin)". `None`: nobody can.
    pub ocr_reader: Option<String>,
    /// Scans and pictures that have yet to be read.
    pub ocr_waiting: usize,
    pub ocr_reading: bool,
    /// The name of the document being read.
    pub ocr_current: Option<String>,
    /// Pages recognised since the index was opened.
    pub ocr_pages_read: u64,
    /// A number that is another one whenever a search may find something
    /// else than before.
    pub changes: u64,
}

#[derive(Debug, Serialize)]
pub struct PreviewRow {
    pub text: String,
    pub highlights: Vec<Range16>,
    pub truncated: bool,
    /// Where the second and every further page begins.
    pub page_starts: Vec<u32>,
}

/// What there is to say of a page that was drawn. The picture itself
/// comes after it (see [`DrawnPage`]).
#[derive(Debug, Serialize)]
pub struct PageRow {
    /// Pages of the document; 1 for most pictures.
    pub pages: u32,
    pub width: u32,
    pub height: u32,
    /// The places on the page that show a match, each with a box for
    /// every line it is on: left, top, width and height, in
    /// [`anything_core::ocr::UNITS`] of the page.
    pub spots: Vec<Vec<[u16; 4]>>,
    /// The matches of the text that are on this page: the number of each
    /// among all, and which of `spots` shows it.
    pub matches: Vec<(usize, usize)>,
    /// The page that each match of the text is on, counted from 0.
    pub match_pages: Vec<u32>,
}

/// A page of a document as it looks.
pub struct DrawnPage {
    pub row: PageRow,
    /// Red, green, blue and full opacity of each pixel, rows from the top:
    /// what a bitmap of Android is filled with.
    pub rgba: Vec<u8>,
}

/// A filter, and what the search language does not understand of it.
#[derive(Debug, Serialize)]
pub struct FilterRow {
    pub name: String,
    pub search: String,
    pub problems: Vec<String>,
}

impl FilterRow {
    fn of(filter: Filter) -> FilterRow {
        FilterRow {
            problems: filter.problems(),
            name: filter.name,
            search: filter.search,
        }
    }
}

/// The search whose results are kept, for the next page of them.
struct Kept {
    request: SearchRequest,
    changes: u64,
    results: Arc<SearchResults>,
}

#[derive(Default)]
struct Searching {
    /// Tells the search that is running to give up.
    cancel: Arc<AtomicBool>,
    kept: Option<Kept>,
}

/// The document whose pages are being looked at: its text and the matches
/// in it are the same for all of them.
struct Shown {
    id: u64,
    results: Arc<SearchResults>,
    preview: Option<Arc<Preview>>,
}

pub struct Session {
    engine: Engine,
    searching: Mutex<Searching>,
    viewer: Mutex<PageViewer>,
    shown: Mutex<Option<Shown>>,
    moving: Mutex<Moving>,
    reads_apart: bool,
    filters_file: PathBuf,
}

impl Session {
    /// Open the index without anybody to read scans and pictures, and
    /// read documents in this process.
    pub fn open(data_dir: &Path) -> Result<Session, ApiError> {
        Session::open_with(data_dir, Recognition::Off, None)
    }

    /// Open the index kept in `data_dir`, making it if there is none, and
    /// start bringing it up to date.
    ///
    /// `recognition` says who reads the text of scans and pictures: on a
    /// phone, a recogniser that the app brings along ([`crate::reader`]).
    /// `worker` is the program that documents are read in (`worker.rs`).
    /// Where it cannot be started they are read in this process, which is
    /// better than not at all; [`StatusRow::reads_apart`] says so.
    pub fn open_with(
        data_dir: &Path,
        recognition: Recognition,
        worker: Option<&Path>,
    ) -> Result<Session, ApiError> {
        let worker = worker.map(Path::to_path_buf).filter(|exe| {
            let answers = WorkerClient::new(exe.clone()).answers();
            if !answers {
                log::warn!("{} does not run here", exe.display());
            }
            answers
        });
        let paths = DataPaths::in_dir(data_dir);
        let filters_file = paths.filters_file();
        let options = EngineOptions {
            paths,
            read_only: false,
            worker_exe: worker.clone(),
            live: true,
            check_now: false,
            recognition,
            file_tables: FileTables::Off,
            online_files: OnlineFiles::System,
        };
        let engine = Engine::open(options).map_err(|e| failed("cannot open the index", e))?;
        let session = Session {
            engine,
            searching: Mutex::new(Searching::default()),
            reads_apart: worker.is_some(),
            viewer: Mutex::new(PageViewer::new(worker)),
            shown: Mutex::new(None),
            moving: Mutex::new(Moving::default()),
            filters_file,
        };
        // What is in the bin is not to be found.
        if !leaves_bin_out(&session.engine.config()) {
            session.set_config(session.config())?;
        }
        Ok(session)
    }

    /// `limit` results of a search, from the one at `offset` on. `None`
    /// when a later search took its place before it was done.
    ///
    /// The results of the last search are kept, so asking for more of them
    /// does not search again as long as the index did not change.
    pub fn search(
        &self,
        request: &Request,
        offset: usize,
        limit: usize,
    ) -> Result<Option<Page>, ApiError> {
        let request = request.to_core();
        let changes = self.engine.change_count();
        let kept = {
            let searching = self.searching.lock().unwrap();
            searching
                .kept
                .as_ref()
                .filter(|kept| kept.request == request && kept.changes == changes)
                .map(|kept| kept.results.clone())
        };
        let results = match kept {
            Some(results) => results,
            None => {
                let cancel = Arc::new(AtomicBool::new(false));
                {
                    let mut searching = self.searching.lock().unwrap();
                    searching.cancel.store(true, Ordering::Relaxed);
                    searching.cancel = cancel.clone();
                }
                let results = match self.engine.search(&request, &cancel) {
                    Ok(results) => Arc::new(results),
                    Err(SearchError::Cancelled) => return Ok(None),
                    Err(e) => return Err(failed("the search failed", e)),
                };
                if cancel.load(Ordering::Relaxed) {
                    return Ok(None);
                }
                self.searching.lock().unwrap().kept = Some(Kept {
                    request: request.clone(),
                    changes,
                    results: results.clone(),
                });
                results
            }
        };
        Ok(Some(self.page(&request, &results, offset, limit)))
    }

    fn page(
        &self,
        request: &SearchRequest,
        results: &SearchResults,
        offset: usize,
        limit: usize,
    ) -> Page {
        let offset = offset.min(results.hits.len());
        let end = offset
            .saturating_add(limit.min(MAX_PAGE))
            .min(results.hits.len());
        let hits = &results.hits[offset..end];
        let ids: Vec<u64> = hits.iter().map(|hit| hit.id).collect();
        let rows = hits
            .iter()
            .zip(self.engine.entries(&ids))
            // An entry that was deleted since the search is passed over.
            .filter_map(|(hit, info)| {
                let info = info?;
                let name_highlights = to_utf16(
                    &info.name,
                    &highlight_name(
                        &info.name,
                        &results.name_terms,
                        &results.name_globs,
                        request.options.match_case,
                    ),
                );
                let excerpt = (hit.flags & HIT_CONTENT != 0)
                    .then(|| self.engine.snippet(&results.plan, hit.id, SNIPPET_BYTES))
                    .flatten()
                    .filter(|snippet| !snippet.text.is_empty())
                    .map(|snippet| Excerpt {
                        highlights: to_utf16(&snippet.text, &snippet.highlights),
                        text: snippet.text,
                    });
                Some(row(info, hit.flags, name_highlights, excerpt))
            })
            .collect();
        Page {
            total: results.hits.len(),
            name_hits: results.name_hits,
            content_hits: results.content_hits,
            elapsed_us: results.elapsed.as_micros() as u64,
            warnings: results.warnings.clone(),
            corrections: results
                .corrections
                .iter()
                .map(|c| CorrectionRow {
                    typed: c.typed.clone(),
                    used: c.used.clone(),
                    inside: c.inside,
                })
                .collect(),
            offset,
            results: rows,
        }
    }

    /// "Did you mean …?" for a search that found `found` results, which is
    /// few. `None` when no other spelling finds more, and when the next
    /// search is asked before this is worked out.
    ///
    /// Asked after the results are on the screen: it searches again, once
    /// for each spelling it considers.
    pub fn suggest(&self, request: &Request, found: usize) -> Option<SuggestionRow> {
        let request = request.to_core();
        // The next search makes this give up, as it does a search.
        let cancel = self.searching.lock().unwrap().cancel.clone();
        let suggestion = self.engine.suggest(&request, found, &cancel)?;
        if cancel.load(Ordering::Relaxed) {
            return None;
        }
        Some(SuggestionRow {
            text: suggestion.text,
            corrections: suggestion
                .corrections
                .into_iter()
                .map(|c| CorrectionRow {
                    typed: c.typed,
                    used: c.used,
                    inside: c.inside,
                })
                .collect(),
            hits: suggestion.hits,
        })
    }

    /// The text of a document as the index has it, with the matches of
    /// the last search marked. `None` for an entry without text.
    pub fn preview(&self, id: u64, max_bytes: usize) -> Option<PreviewRow> {
        let results = self
            .searching
            .lock()
            .unwrap()
            .kept
            .as_ref()
            .map(|kept| kept.results.clone())?;
        let preview = self
            .engine
            .preview(&results.plan, id, max_bytes, PREVIEW_MATCHES)?;
        let starts: Vec<(usize, usize)> = preview.page_starts.iter().map(|&s| (s, s)).collect();
        Some(PreviewRow {
            highlights: to_utf16(&preview.text, &preview.highlights),
            page_starts: to_utf16(&preview.text, &starts)
                .into_iter()
                .map(|[start, _]| start)
                .collect(),
            truncated: preview.truncated,
            text: preview.text,
        })
    }

    /// Page `page` (counted from 0) of a result as it looks, no wider and
    /// no higher than `fit`, with the places that show a match of the last
    /// search.
    ///
    /// One page is drawn at a time: whoever turns pages faster than that
    /// waits, and does better to ask only for the page that is looked at.
    pub fn draw_page(&self, id: u64, page: u32, fit: (u32, u32)) -> Result<DrawnPage, ApiError> {
        let info = self
            .engine
            .entry(id)
            .ok_or_else(|| ApiError("This file no longer exists".into()))?;
        let path = PathBuf::from(info.path());
        let view = self
            .viewer
            .lock()
            .unwrap()
            .view(&path, page, fit)
            .map_err(|e| {
                // Said once by whoever read the file, and once more by
                // whoever asked for it.
                let reason = e.to_string();
                let reason = reason.trim_start_matches("cannot parse document: ");
                failed(&format!("{} cannot be shown", info.name), reason)
            })?;
        let mut words = view.words;
        // What was recognised on the page comes after what was typed on
        // it, as in the text of the document.
        if let Some(read) = self.engine.recognized_page(&path, page) {
            words.lines.extend(read.lines);
        }
        let mut row = PageRow {
            pages: view.pages,
            width: view.width,
            height: view.height,
            spots: Vec::new(),
            matches: Vec::new(),
            match_pages: Vec::new(),
        };
        if let Some(preview) = self.shown_text(id) {
            let marks = marks(&preview, page, &words);
            row.matches = marks
                .matches
                .iter()
                .filter_map(|&(number, _)| Some((number, current_spot(&marks, number)?)))
                .collect();
            row.spots = marks.spots.into_iter().map(|spot| spot.boxes).collect();
            row.match_pages = preview
                .highlights
                .iter()
                .map(|&(start, _)| preview.page_at(start) as u32 - 1)
                .collect();
        }
        let mut rgba = Vec::with_capacity(view.rgb.len() / 3 * 4);
        for pixel in view.rgb.as_chunks::<3>().0 {
            rgba.extend_from_slice(&[pixel[0], pixel[1], pixel[2], 255]);
        }
        Ok(DrawnPage { row, rgba })
    }

    /// The text of the document whose pages are looked at, with the
    /// matches of the last search. `None` when it has none.
    fn shown_text(&self, id: u64) -> Option<Arc<Preview>> {
        let results = self
            .searching
            .lock()
            .unwrap()
            .kept
            .as_ref()
            .map(|kept| kept.results.clone())?;
        let mut shown = self.shown.lock().unwrap();
        if let Some(known) = shown.as_ref() {
            if known.id == id && Arc::ptr_eq(&known.results, &results) {
                return known.preview.clone();
            }
        }
        let preview = self
            .engine
            .preview(&results.plan, id, PAGED_TEXT_BYTES, PREVIEW_MATCHES)
            .map(Arc::new);
        *shown = Some(Shown {
            id,
            results,
            preview: preview.clone(),
        });
        preview
    }

    /// The filters, in the order the app lists them.
    pub fn filters(&self) -> Vec<FilterRow> {
        filters::load(&self.filters_file)
            .into_iter()
            .map(FilterRow::of)
            .collect()
    }

    /// Keep these filters. Returns them as they are kept: without spaces
    /// around names, and every name once.
    pub fn set_filters(&self, list: Vec<Filter>) -> Result<Vec<FilterRow>, ApiError> {
        filters::save(&self.filters_file, &list)
            .map_err(|e| failed("cannot save the filters", e))?;
        Ok(self.filters())
    }

    /// Look at what moving files and folders into a folder would do.
    /// Nothing is done yet: that is for [`Session::carry_out`].
    pub fn plan_move(&self, paths: &[String], folder: &str) -> Result<PlanRow, ApiError> {
        let plan = moving::plan(paths, folder).map_err(ApiError)?;
        let mut moving = self.moving.lock().unwrap();
        if moving.progress.is_some() {
            return Err(ApiError("Files are still being moved".into()));
        }
        let row = PlanRow::of(&plan);
        moving.plan = Some(plan);
        Ok(row)
    }

    /// Make the move that was looked at last. `answer` says what to do
    /// about names that are taken: `skip`, `replace` (the one that is
    /// there goes into the bin) or `keep_both`.
    pub fn carry_out(&self, answer: &str, bin: &Bin) -> Result<MovedRow, ApiError> {
        let answer =
            moves::answer(answer).ok_or_else(|| ApiError(format!("not an answer: {answer}")))?;
        let (plan, progress) = {
            let mut moving = self.moving.lock().unwrap();
            if moving.progress.is_some() {
                return Err(ApiError("Files are still being moved".into()));
            }
            let plan = moving
                .plan
                .take()
                .ok_or_else(|| ApiError("There is nothing to be moved".into()))?;
            let progress: Arc<Progress> = Arc::default();
            moving.progress = Some(progress.clone());
            (plan, progress)
        };
        let _done = UnderWay(&self.moving);
        let outcome = moving::carry_out(&plan, answer, &progress, &|path| match bin
            .put(&[path.to_string()])
            .reason
        {
            Some(reason) => Err(reason),
            None => Ok(()),
        });
        self.moving.lock().unwrap().made = outcome.made();
        self.paths_changed(&moves::changed(&plan, &outcome));
        Ok(MovedRow::of(&plan, &outcome))
    }

    /// How far the move that is under way has come.
    pub fn move_progress(&self) -> Option<StandRow> {
        let progress = self.moving.lock().unwrap().progress.clone()?;
        Some(StandRow::of(&progress))
    }

    /// Begin no more of the move that is under way.
    pub fn stop_moving(&self) {
        if let Some(progress) = &self.moving.lock().unwrap().progress {
            progress.stop();
        }
    }

    /// Move everything that was moved last to where it was. `None` when
    /// there is nothing to take back.
    pub fn take_back(&self, bin: &Bin) -> Result<Option<BackRow>, ApiError> {
        let (made, progress) = {
            let mut moving = self.moving.lock().unwrap();
            if moving.progress.is_some() {
                return Err(ApiError("Files are still being moved".into()));
            }
            let Some(made) = moving.made.take() else {
                return Ok(None);
            };
            let progress: Arc<Progress> = Arc::default();
            moving.progress = Some(progress.clone());
            (made, progress)
        };
        let _done = UnderWay(&self.moving);
        let outcome = moving::take_back(&made, &progress, &|paths| bin.bring_back(paths));
        self.paths_changed(&moves::changed_back(&made, &outcome));
        let row = BackRow::of(&outcome);
        self.moving.lock().unwrap().made = outcome.left;
        Ok(Some(row))
    }

    /// Put files and folders into the bin.
    pub fn delete(&self, paths: &[String], bin: &Bin) -> Outcome {
        let outcome = bin.put(paths);
        self.paths_changed(&outcome.from());
        outcome
    }

    /// Put things in the bin back to where they were.
    pub fn restore(&self, ids: &[String], bin: &Bin) -> Outcome {
        let outcome = bin.restore(ids);
        self.paths_changed(&outcome.to());
        outcome
    }

    pub fn status(&self) -> StatusRow {
        let status = self.engine.status();
        StatusRow {
            busy: status.busy,
            scanning: status.scanning,
            scanned_entries: status.scanned_entries,
            entries: status.entries,
            folders: status.folders,
            content_pending: status.content_pending,
            content_indexed: status.content_indexed,
            content_failed: status.content_failed,
            current_file: status.current_file,
            files_read: status.files_read,
            watch: match status.watch {
                WatchStatus::Off => "off",
                WatchStatus::Active => "active",
                WatchStatus::Limited => "limited",
            },
            missing_roots: status.missing_roots,
            last_checked: status.last_checked,
            index_bytes: status.index_bytes,
            index_error: status.index_error,
            reads_apart: self.reads_apart,
            ocr_enabled: status.ocr.enabled,
            ocr_reader: status.ocr.reader,
            ocr_waiting: status.ocr.waiting,
            ocr_reading: status.ocr.reading,
            ocr_current: status.ocr.current.map(|(name, _, _)| name),
            ocr_pages_read: status.ocr.pages_read,
            changes: self.engine.change_count(),
        }
    }

    /// The settings of the index (`config.json` of the engine). That the
    /// bin is left out is not said: it is no setting.
    pub fn config(&self) -> Config {
        let mut config = self.engine.config();
        config.exclude.retain(|pattern| pattern != trash::FOLDER);
        config
    }

    pub fn set_config(&self, mut config: Config) -> Result<(), ApiError> {
        if !leaves_bin_out(&config) {
            config.exclude.push(trash::FOLDER.to_string());
        }
        self.engine
            .set_config(config)
            .map_err(|e| failed("cannot save the settings", e))
    }

    /// Index a folder. Returns its path as the engine writes it.
    pub fn add_root(&self, path: &str, read_contents: bool) -> Result<String, ApiError> {
        self.engine
            .add_root_reading(path, read_contents)
            .map_err(|e| failed("cannot add the folder", e))
    }

    pub fn remove_root(&self, path: &str) -> Result<(), ApiError> {
        self.engine
            .remove_root(path)
            .map_err(|e| failed("cannot remove the folder", e))
    }

    /// Leave a folder out, with everything in it.
    pub fn exclude_folder(&self, path: &str) -> Result<String, ApiError> {
        self.engine
            .exclude_folder(path)
            .map_err(|e| failed("cannot leave the folder out", e))
    }

    pub fn include_folder(&self, path: &str) -> Result<bool, ApiError> {
        self.engine
            .include_folder(path)
            .map_err(|e| failed("cannot take the folder back in", e))
    }

    /// Go through all folders for changes now.
    pub fn rescan(&self) {
        self.engine.rescan();
    }

    /// The files at these paths were created, changed or deleted by the
    /// app itself: their folders are looked at again right away.
    pub fn paths_changed(&self, paths: &[String]) {
        self.engine
            .paths_changed(paths.iter().map(std::path::PathBuf::from).collect());
    }

    /// A result was opened or shared: list it higher from now on.
    pub fn record_use(&self, id: u64) -> Result<(), ApiError> {
        self.engine
            .record_use(&[id])
            .map_err(|e| failed("cannot remember what was opened", e))
    }

    /// Wait until nothing is being scanned or read. `false` on timeout.
    pub fn wait_idle(&self, timeout_ms: u64) -> bool {
        self.engine
            .wait_idle(Some(std::time::Duration::from_millis(timeout_ms)))
    }

    /// Stop the work in the background and write everything down.
    pub fn shutdown(&self) {
        self.searching
            .lock()
            .unwrap()
            .cancel
            .store(true, Ordering::Relaxed);
        self.engine.shutdown();
    }
}

/// A move is under way for as long as this is there, however it ends.
struct UnderWay<'a>(&'a Mutex<Moving>);

impl Drop for UnderWay<'_> {
    fn drop(&mut self) {
        let mut moving = self.0.lock().unwrap_or_else(|e| e.into_inner());
        moving.progress = None;
    }
}

fn leaves_bin_out(config: &Config) -> bool {
    config
        .exclude
        .iter()
        .any(|pattern| pattern == trash::FOLDER)
}

/// Whether a file can be shown as pages.
fn is_paged(info: &EntryInfo) -> bool {
    !info.is_dir
        && !info.online
        && (1..=MAX_PAGED_BYTES).contains(&info.size)
        && (filetypes::content_kind_for_name(&info.name) == Some(ContentKind::Pdf)
            || filetypes::is_ocr_image_name(&info.name))
}

/// What is wrong with a search that is to be a filter, for whoever is
/// writing it.
pub fn filter_problems(search: &str) -> Vec<String> {
    Filter::new("", search).problems()
}

/// The filters a new installation has.
pub fn standard_filters() -> Vec<FilterRow> {
    filters::standard().into_iter().map(FilterRow::of).collect()
}

fn row(
    info: EntryInfo,
    flags: u8,
    name_highlights: Vec<Range16>,
    excerpt: Option<Excerpt>,
) -> ResultRow {
    // What is being read is not said per result: `ContentState` is the
    // engine's, and the status says how much is left.
    let _: ContentState = info.content;
    ResultRow {
        paged: is_paged(&info),
        id: info.id,
        is_dir: info.is_dir,
        size: info.size,
        // The engine counts in nanoseconds.
        mtime: info.mtime.div_euclid(1_000_000_000),
        category: category_name(info.category),
        by_name: flags & HIT_NAME != 0,
        by_content: flags & HIT_CONTENT != 0,
        name_highlights,
        excerpt,
        name: info.name,
        dir: info.dir,
    }
}

/// The name the app knows a kind of file by.
pub fn category_name(category: Category) -> &'static str {
    match category {
        Category::Other => "other",
        Category::Folder => "folder",
        Category::Document => "document",
        Category::Pdf => "pdf",
        Category::Spreadsheet => "spreadsheet",
        Category::Presentation => "presentation",
        Category::Text => "text",
        Category::Code => "code",
        Category::Image => "image",
        Category::Audio => "audio",
        Category::Video => "video",
        Category::Archive => "archive",
        Category::Executable => "executable",
        Category::Ebook => "ebook",
    }
}

/// Byte ranges of `text` (ascending, on character boundaries) as ranges of
/// UTF-16 code units. One walk over the text, however many ranges.
pub fn to_utf16(text: &str, ranges: &[(usize, usize)]) -> Vec<Range16> {
    let mut out = Vec::with_capacity(ranges.len());
    let mut chars = text.char_indices();
    let mut bytes = 0;
    let mut units = 0u32;
    let mut advance = |to: usize| {
        while bytes < to {
            match chars.next() {
                Some((at, c)) => {
                    bytes = at + c.len_utf8();
                    units += c.len_utf16() as u32;
                }
                None => break,
            }
        }
        units
    };
    for &(start, end) in ranges {
        let start = advance(start);
        let end = advance(end);
        out.push([start, end]);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;

    fn request(text: &str) -> Request {
        Request {
            text: text.into(),
            ..Request::default()
        }
    }

    /// A folder of files and a session that has read them.
    fn indexed(files: &[(&str, &str)]) -> (tempfile::TempDir, Session) {
        let dir = tempfile::tempdir().unwrap();
        let docs = dir.path().join("docs");
        for (name, text) in files {
            let path = docs.join(name);
            fs::create_dir_all(path.parent().unwrap()).unwrap();
            fs::write(path, text).unwrap();
        }
        let session = Session::open(&dir.path().join("data")).unwrap();
        session
            .add_root(docs.to_str().unwrap(), true)
            .expect("the folder is added");
        assert!(session.wait_idle(60_000), "indexing takes too long");
        (dir, session)
    }

    #[test]
    fn utf16_positions_count_as_the_jvm_counts() {
        // é is two bytes and one unit; 😀 is four bytes and two units.
        let text = "é😀ab";
        assert_eq!(to_utf16(text, &[(0, 2)]), [[0, 1]]);
        assert_eq!(to_utf16(text, &[(2, 6)]), [[1, 3]]);
        assert_eq!(to_utf16(text, &[(6, 8)]), [[3, 5]]);
        assert_eq!(
            to_utf16(text, &[(0, 2), (6, 7), (7, 8)]),
            [[0, 1], [3, 4], [4, 5]]
        );
        assert_eq!(to_utf16(text, &[(8, 8)]), [[5, 5]]);
        assert_eq!(to_utf16("", &[]), Vec::<Range16>::new());
    }

    #[test]
    fn files_are_found_by_name_and_by_text() {
        let (_dir, session) = indexed(&[
            ("holiday plan.txt", "We leave for the mountains in August."),
            ("notes/shopping.md", "bread, butter and a holiday guide"),
            ("budget.csv", "rent;1200"),
        ]);
        let page = session.search(&request("holiday"), 0, 50).unwrap().unwrap();
        assert_eq!(page.total, 2);
        assert_eq!(page.name_hits, 1);
        assert_eq!(page.content_hits, 1);

        // The name comes before the text.
        let first = &page.results[0];
        assert_eq!(first.name, "holiday plan.txt");
        assert!(first.by_name && !first.by_content);
        assert_eq!(first.name_highlights, [[0, 7]]);
        assert_eq!(first.category, "text");
        assert!(first.dir.ends_with("docs"));

        let second = &page.results[1];
        assert_eq!(second.name, "shopping.md");
        assert!(second.by_content);
        let excerpt = second.excerpt.as_ref().expect("an excerpt of the text");
        let [start, end] = excerpt.highlights[0];
        let marked: String = excerpt
            .text
            .encode_utf16()
            .skip(start as usize)
            .take((end - start) as usize)
            .map(|unit| char::from_u32(unit as u32).unwrap())
            .collect();
        assert_eq!(marked, "holiday");
    }

    #[test]
    fn a_result_says_when_its_file_was_changed_in_seconds() {
        let (dir, session) = indexed(&[("letter.txt", "Dear all")]);
        let changed = std::time::UNIX_EPOCH + std::time::Duration::from_millis(1_700_000_000_750);
        fs::File::options()
            .write(true)
            .open(dir.path().join("docs/letter.txt"))
            .unwrap()
            .set_modified(changed)
            .unwrap();
        session.rescan();
        assert!(session.wait_idle(60_000), "indexing takes too long");
        let page = session.search(&request("letter"), 0, 50).unwrap().unwrap();
        assert_eq!(page.results[0].mtime, 1_700_000_000);
    }

    #[test]
    fn results_come_in_pages_without_searching_again() {
        let files: Vec<(String, String)> = (0..30)
            .map(|i| {
                (
                    format!("report-{i:02}.txt"),
                    format!("figures of month {i}"),
                )
            })
            .collect();
        let files: Vec<(&str, &str)> = files
            .iter()
            .map(|(n, t)| (n.as_str(), t.as_str()))
            .collect();
        let (_dir, session) = indexed(&files);

        let mut asked = request("report");
        asked.sort = "name".into();
        let first = session.search(&asked, 0, 10).unwrap().unwrap();
        assert_eq!(first.total, 30);
        assert_eq!(first.results.len(), 10);
        assert_eq!(first.results[0].name, "report-00.txt");

        let second = session.search(&asked, 10, 10).unwrap().unwrap();
        assert_eq!(second.offset, 10);
        assert_eq!(second.results[0].name, "report-10.txt");
        // The same search, not another one.
        assert_eq!(second.elapsed_us, first.elapsed_us);

        let beyond = session.search(&asked, 100, 10).unwrap().unwrap();
        assert_eq!(beyond.total, 30);
        assert!(beyond.results.is_empty());
    }

    #[test]
    fn a_filter_narrows_the_search() {
        let (_dir, session) = indexed(&[
            ("trip.txt", "the trip"),
            ("trip.jpg", "not a picture"),
            ("trip notes.md", "more of the trip"),
        ]);
        let mut asked = request("trip");
        asked.filter = "ext:jpg".into();
        let page = session.search(&asked, 0, 50).unwrap().unwrap();
        assert_eq!(page.total, 1);
        assert_eq!(page.results[0].name, "trip.jpg");
        assert_eq!(page.results[0].category, "image");
    }

    #[test]
    fn a_misspelt_word_is_forgiven_and_said() {
        let (_dir, session) = indexed(&[("letter.txt", "Please confirm that you receive this.")]);
        let page = session.search(&request("recieve"), 0, 50).unwrap().unwrap();
        assert_eq!(page.total, 1);
        assert_eq!(page.corrections.len(), 1);
        assert_eq!(page.corrections[0].typed, "recieve");
        assert_eq!(page.corrections[0].used, ["receive"]);
    }

    #[test]
    fn another_spelling_is_suggested_when_it_finds_more() {
        let mut files: Vec<(String, String)> = (0..12)
            .map(|i| {
                (
                    format!("letter {i}.txt"),
                    "we will receive the parcel".to_string(),
                )
            })
            .collect();
        // Somebody else's misspelling: the word exists, once.
        files.push(("typo.txt".into(), "did you recieve it".into()));
        let files: Vec<(&str, &str)> = files
            .iter()
            .map(|(n, t)| (n.as_str(), t.as_str()))
            .collect();
        let (_dir, session) = indexed(&files);

        let asked = request("recieve");
        let page = session.search(&asked, 0, 50).unwrap().unwrap();
        assert_eq!(page.total, 1, "the word is found as it was typed");
        assert!(page.corrections.is_empty());

        let suggestion = session.suggest(&asked, page.total).expect("a suggestion");
        assert_eq!(suggestion.text, "receive");
        assert_eq!(suggestion.hits, 12);
        assert_eq!(suggestion.corrections[0].typed, "recieve");

        // A search that finds plenty is left alone.
        let plenty = request("receive");
        let page = session.search(&plenty, 0, 50).unwrap().unwrap();
        assert!(session.suggest(&plenty, page.total).is_none());
    }

    #[test]
    fn a_file_the_app_deleted_is_gone_from_the_results_at_once() {
        let (dir, session) = indexed(&[("gone.txt", "soon deleted"), ("stays.txt", "not deleted")]);
        let path = dir.path().join("docs").join("gone.txt");
        fs::remove_file(&path).unwrap();
        session.paths_changed(&[path.to_str().unwrap().to_string()]);
        // The folder is listed again in the background.
        let gone = (0..100).any(|_| {
            std::thread::sleep(std::time::Duration::from_millis(50));
            session
                .search(&request("deleted"), 0, 50)
                .unwrap()
                .unwrap()
                .total
                == 1
        });
        assert!(gone, "the deleted file is no longer found");
    }

    #[test]
    fn a_preview_marks_the_words_of_the_last_search() {
        let (_dir, session) = indexed(&[("poem.txt", "Über allen Gipfeln\nist Ruh")]);
        let page = session.search(&request("gipfeln"), 0, 50).unwrap().unwrap();
        let preview = session.preview(page.results[0].id, 1 << 20).unwrap();
        assert!(preview.text.starts_with("Über allen Gipfeln"));
        // "Über allen " is eleven characters, twelve bytes.
        assert_eq!(preview.highlights, [[11, 18]]);
        assert!(!preview.truncated);
    }

    /// Wait until a search finds this many.
    fn comes_to(session: &Session, text: &str, total: usize) -> bool {
        (0..100).any(|_| {
            std::thread::sleep(std::time::Duration::from_millis(50));
            let page = session.search(&request(text), 0, 50).unwrap().unwrap();
            page.total == total
        })
    }

    fn path(dir: &tempfile::TempDir, inside: &str) -> String {
        dir.path().join(inside).to_str().unwrap().to_string()
    }

    #[test]
    fn filters_are_kept_and_what_is_wrong_with_them_is_said() {
        let dir = tempfile::tempdir().unwrap();
        let session = Session::open(dir.path()).unwrap();
        let names = |rows: &[FilterRow]| -> Vec<String> {
            rows.iter().map(|row| row.name.clone()).collect()
        };
        let standard = names(&standard_filters());
        assert_eq!(names(&session.filters()), standard);
        assert!(standard.contains(&"Images".to_string()));

        let kept = session
            .set_filters(vec![
                Filter::new(" Bills ", "ext:pdf invoice"),
                Filter::new("bills", "twice the same name"),
                Filter::new("Ships", "type:spaceship"),
            ])
            .unwrap();
        assert_eq!(names(&kept), ["Bills", "Ships"]);
        assert!(kept[0].problems.is_empty());
        assert_eq!(kept[1].problems, filter_problems("type:spaceship"));
        assert_eq!(kept[1].problems.len(), 1);
        drop(session);
        let session = Session::open(dir.path()).unwrap();
        assert_eq!(names(&session.filters()), ["Bills", "Ships"]);
    }

    #[test]
    fn files_are_moved_and_moved_back() {
        let (dir, session) = indexed(&[
            ("in/letter.txt", "dear walrus"),
            ("in/list.txt", "walrus and carpenter"),
            ("out/letter.txt", "an older walrus"),
        ]);
        let bin = Bin::new(&[path(&dir, "docs")]);
        let (letter, list) = (
            path(&dir, "docs/in/letter.txt"),
            path(&dir, "docs/in/list.txt"),
        );
        let out = path(&dir, "docs/out");
        // Nothing has been looked at yet, and nothing was moved.
        assert!(session.carry_out("skip", &bin).is_err());
        assert!(session.take_back(&bin).unwrap().is_none());
        assert!(session
            .plan_move(std::slice::from_ref(&letter), &path(&dir, "nowhere"))
            .is_err());

        let plan = session
            .plan_move(&[letter.clone(), list.clone()], &out)
            .unwrap();
        assert_eq!((plan.count, plan.taken.len()), (2, 1));
        assert_eq!(plan.taken[0].name, "letter.txt");
        assert!(session.carry_out("whatever", &bin).is_err());
        assert!(session.move_progress().is_none());
        let moved = session.carry_out("replace", &bin).unwrap();
        assert_eq!((moved.moved, moved.replaced, moved.failed), (2, 1, 0));
        assert_eq!(moved.only, None);
        let read = |inside: &str| fs::read_to_string(path(&dir, inside)).ok();
        assert_eq!(read("docs/out/letter.txt").as_deref(), Some("dear walrus"));
        assert_eq!(read("docs/in/letter.txt"), None);
        assert_eq!(bin.list().len(), 1, "what made room is in the bin");
        assert!(session.move_progress().is_none());
        // What is in the bin is not found.
        assert!(comes_to(&session, "walrus", 2));
        assert_eq!(session.config().exclude, Config::default().exclude);

        let back = session.take_back(&bin).unwrap().unwrap();
        assert_eq!((back.back, back.put_away, back.more), (2, 0, false));
        assert_eq!(read("docs/in/letter.txt").as_deref(), Some("dear walrus"));
        assert_eq!(
            read("docs/out/letter.txt").as_deref(),
            Some("an older walrus")
        );
        assert!(bin.list().is_empty());
        assert!(comes_to(&session, "walrus", 3));
        assert!(session.take_back(&bin).unwrap().is_none(), "only once");
    }

    #[test]
    fn what_is_deleted_is_not_found_until_it_is_put_back() {
        let (dir, session) = indexed(&[
            ("gone/one.txt", "a walrus"),
            ("gone/two.txt", "another walrus"),
            ("stays.txt", "the last walrus"),
        ]);
        // Not even when hidden files are indexed.
        let mut config = session.config();
        config.index_hidden = true;
        session.set_config(config).unwrap();
        assert!(session.wait_idle(60_000));
        let bin = Bin::new(&[path(&dir, "docs")]);
        let outcome = session.delete(&[path(&dir, "docs/gone")], &bin);
        assert_eq!((outcome.done.len(), outcome.failed), (1, 0));
        assert!(comes_to(&session, "walrus", 1));
        session.rescan();
        assert!(session.wait_idle(60_000));
        assert_eq!(
            session
                .search(&request("walrus"), 0, 9)
                .unwrap()
                .unwrap()
                .total,
            1
        );

        let back = session.restore(&[outcome.done[0].1.clone()], &bin);
        assert_eq!(back.failed, 0);
        assert!(comes_to(&session, "walrus", 3));
    }

    #[test]
    fn the_status_and_the_settings_say_what_is_indexed() {
        let (dir, session) = indexed(&[("a.txt", "one"), ("sub/b.txt", "two")]);
        let status = session.status();
        assert!(!status.busy);
        assert_eq!(status.entries, 3, "two files and a folder");
        assert_eq!(status.content_indexed, 2);
        assert_eq!(status.content_pending, 0);

        let config = session.config();
        assert_eq!(config.roots.len(), 1);

        // A folder that is left out is gone from the results.
        let sub = dir.path().join("docs").join("sub");
        session.exclude_folder(sub.to_str().unwrap()).unwrap();
        assert!(session.wait_idle(60_000));
        let page = session.search(&request("b.txt"), 0, 50).unwrap().unwrap();
        assert_eq!(page.total, 0);
        assert!(session.status().changes > status.changes);
    }

    #[test]
    fn the_index_is_there_again_after_a_restart() {
        let (dir, session) = indexed(&[("kept.txt", "still here tomorrow")]);
        session.shutdown();
        drop(session);

        let session = Session::open(&dir.path().join("data")).unwrap();
        assert!(session.wait_idle(60_000));
        let page = session
            .search(&request("tomorrow"), 0, 50)
            .unwrap()
            .unwrap();
        assert_eq!(page.total, 1);
        assert_eq!(page.results[0].name, "kept.txt");
    }
}
