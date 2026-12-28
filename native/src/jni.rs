//! What the JVM calls: the native methods of
//! `io.github.prashp.anything.engine.Native`.
//!
//! A session is handed to the JVM as a number (the address of the
//! [`Session`]) by `open` and taken back by `close`. The Kotlin class
//! `Engine` is the only caller, and it sees to it that no call is made
//! with a number that `close` has taken back.
//!
//! Whatever is more than a number or a string crosses as JSON. A failure
//! is thrown as a `RuntimeException` with the reason as its message, and
//! so is a panic: nothing unwinds into the JVM.

use std::path::Path;
use std::sync::Arc;

use anything_core::engine::Recognition;
use anything_core::ocr::Recognizer;

use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JClass, JObject, JString};
use jni::sys::{jboolean, jint, jlong};
use jni::{Env, EnvUnowned};
use serde::Serialize;

use crate::reader::JvmReader;
use crate::session::{self, ApiError, Request, Session};
use crate::trash::Bin;

/// A failure of the engine or of JNI itself.
#[derive(Debug)]
enum Failure {
    Api(ApiError),
    Jni(jni::errors::Error),
}

impl std::fmt::Display for Failure {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Failure::Api(e) => write!(f, "{e}"),
            Failure::Jni(e) => write!(f, "{e}"),
        }
    }
}

impl std::error::Error for Failure {}

impl From<jni::errors::Error> for Failure {
    fn from(e: jni::errors::Error) -> Self {
        Failure::Jni(e)
    }
}

impl From<ApiError> for Failure {
    fn from(e: ApiError) -> Self {
        Failure::Api(e)
    }
}

fn failure(message: impl Into<String>) -> Failure {
    Failure::Api(ApiError(message.into()))
}

/// The session behind a handle.
///
/// # Safety
/// `handle` is 0 or what `open` returned, and `close` has not been called
/// with it.
unsafe fn session<'a>(handle: jlong) -> Result<&'a Session, Failure> {
    (handle as *const Session)
        .as_ref()
        .ok_or_else(|| failure("the engine is closed"))
}

fn json<'local>(env: &mut Env<'local>, value: &impl Serialize) -> Result<JString<'local>, Failure> {
    let text = serde_json::to_string(value).map_err(|e| failure(e.to_string()))?;
    Ok(JString::from_str(env, text)?)
}

/// A list of strings that crossed as a JSON array.
fn strings(env: &mut Env<'_>, list: &JString<'_>) -> Result<Vec<String>, Failure> {
    let list = list.try_to_string(env)?;
    serde_json::from_str(&list).map_err(|e| failure(format!("not a list of strings: {e}")))
}

#[cfg(target_os = "android")]
fn start_logging() {
    android_logger::init_once(
        android_logger::Config::default()
            .with_max_level(log::LevelFilter::Info)
            .with_tag("anything"),
    );
}

#[cfg(not(target_os = "android"))]
fn start_logging() {}

/// `long open(String dataDir, PageReader reader, String readerName,
/// String readerLanguages, String worker)`: `reader` reads the text of
/// scans and pictures (see [`crate::reader`]), or is null where nobody
/// does; its name is for people, its languages are separated by commas.
/// `worker` is the path of the program that documents are read in, or null.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_open<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    data_dir: JString<'local>,
    reader: JObject<'local>,
    reader_name: JString<'local>,
    reader_languages: JString<'local>,
    worker: JString<'local>,
) -> jlong {
    env.with_env(|env| -> Result<jlong, Failure> {
        start_logging();
        let data_dir = data_dir.try_to_string(env)?;
        let recognition = if reader.is_null() {
            Recognition::Off
        } else {
            let name = reader_name.try_to_string(env)?;
            let languages = reader_languages
                .try_to_string(env)?
                .split(',')
                .map(str::trim)
                .filter(|language| !language.is_empty())
                .map(str::to_string)
                .collect();
            let reader = JvmReader::new(env.get_java_vm()?, env.new_global_ref(&reader)?);
            Recognition::With(Recognizer::hosted(&name, languages, Arc::new(reader)))
        };
        let worker = if worker.is_null() {
            None
        } else {
            Some(worker.try_to_string(env)?)
        };
        let session = Session::open_with(
            Path::new(&data_dir),
            recognition,
            worker.as_deref().map(Path::new),
        )?;
        Ok(Box::into_raw(Box::new(session)) as jlong)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `void close(long handle)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_close<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    env.with_env(|_env| -> Result<(), Failure> {
        let session = handle as *mut Session;
        if !session.is_null() {
            // SAFETY: the handle is what `open` returned, and the caller
            // does not use it again.
            let session = unsafe { Box::from_raw(session) };
            session.shutdown();
        }
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String search(long handle, String request, int offset, int limit)`:
/// a page of results as JSON, or null when a later search took its place.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_search<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    request: JString<'local>,
    offset: jint,
    limit: jint,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let request = request.try_to_string(env)?;
        let request: Request = serde_json::from_str(&request)
            .map_err(|e| failure(format!("not a search request: {e}")))?;
        let page = session.search(&request, offset.max(0) as usize, limit.max(0) as usize)?;
        match page {
            Some(page) => json(env, &page),
            None => Ok(JString::null()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String suggest(long handle, String request, int found)`: another
/// spelling of a search that found little, as JSON, or null.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_suggest<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    request: JString<'local>,
    found: jint,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let request = request.try_to_string(env)?;
        let request: Request = serde_json::from_str(&request)
            .map_err(|e| failure(format!("not a search request: {e}")))?;
        match session.suggest(&request, found.max(0) as usize) {
            Some(suggestion) => json(env, &suggestion),
            None => Ok(JString::null()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `void pathsChanged(long handle, String paths)`: a JSON array of paths
/// that the app itself created, changed or deleted.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_pathsChanged<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    paths: JString<'local>,
) {
    env.with_env(|env| -> Result<(), Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let paths = strings(env, &paths)?;
        session.paths_changed(&paths);
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String preview(long handle, long id, int maxBytes)`: the text of a
/// document as JSON, or null when the index has none for it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_preview<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    id: jlong,
    max_bytes: jint,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        match session.preview(id as u64, max_bytes.max(0) as usize) {
            Some(preview) => json(env, &preview),
            None => Ok(JString::null()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String status(long handle)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_status<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        json(env, &session.status())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String config(long handle)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_config<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        json(env, &session.config())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `void setConfig(long handle, String config)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_setConfig<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    config: JString<'local>,
) {
    env.with_env(|env| -> Result<(), Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let config = config.try_to_string(env)?;
        let config =
            serde_json::from_str(&config).map_err(|e| failure(format!("not the settings: {e}")))?;
        Ok(session.set_config(config)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String addRoot(long handle, String path, boolean readContents)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_addRoot<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    path: JString<'local>,
    read_contents: jboolean,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let path = path.try_to_string(env)?;
        let added = session.add_root(&path, read_contents)?;
        Ok(JString::from_str(env, added)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `void removeRoot(long handle, String path)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_removeRoot<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    path: JString<'local>,
) {
    env.with_env(|env| -> Result<(), Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let path = path.try_to_string(env)?;
        Ok(session.remove_root(&path)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String excludeFolder(long handle, String path)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_excludeFolder<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    path: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let path = path.try_to_string(env)?;
        let excluded = session.exclude_folder(&path)?;
        Ok(JString::from_str(env, excluded)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `boolean includeFolder(long handle, String path)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_includeFolder<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    path: JString<'local>,
) -> jboolean {
    env.with_env(|env| -> Result<jboolean, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let path = path.try_to_string(env)?;
        Ok(session.include_folder(&path)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `void rescan(long handle)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_rescan<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    env.with_env(|_env| -> Result<(), Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        session.rescan();
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `void recordUse(long handle, long id)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_recordUse<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    id: jlong,
) {
    env.with_env(|_env| -> Result<(), Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        Ok(session.record_use(id as u64)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `boolean waitIdle(long handle, long timeoutMillis)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_waitIdle<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    timeout_ms: jlong,
) -> jboolean {
    env.with_env(|_env| -> Result<jboolean, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        Ok(session.wait_idle(timeout_ms.max(0) as u64))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `byte[] page(long handle, long id, int page, int maxWidth, int maxHeight)`:
/// a page of a document as it looks. First the length of what is said of it
/// (four bytes, the lowest first), then that, as JSON, then its pixels: red,
/// green, blue and opacity of each.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_page<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    id: jlong,
    page: jint,
    max_width: jint,
    max_height: jint,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<JByteArray<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let fit = (max_width.max(1) as u32, max_height.max(1) as u32);
        let drawn = session.draw_page(id as u64, page.max(0) as u32, fit)?;
        let row = serde_json::to_vec(&drawn.row).map_err(|e| failure(e.to_string()))?;
        let mut bytes = Vec::with_capacity(4 + row.len() + drawn.rgba.len());
        bytes.extend_from_slice(&(row.len() as u32).to_le_bytes());
        bytes.extend_from_slice(&row);
        bytes.extend_from_slice(&drawn.rgba);
        Ok(env.byte_array_from_slice(&bytes)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String filters(long handle)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_filters<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        json(env, &session.filters())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String setFilters(long handle, String filters)`: keeps them, and returns
/// them as they are kept.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_setFilters<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    filters: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let filters = filters.try_to_string(env)?;
        let filters = serde_json::from_str(&filters)
            .map_err(|e| failure(format!("not a list of filters: {e}")))?;
        json(env, &session.set_filters(filters)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String standardFilters()`: those of a new installation.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_standardFilters<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        json(env, &session::standard_filters())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String filterProblems(String search)`: what the search language does not
/// understand of it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_filterProblems<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    search: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        let search = search.try_to_string(env)?;
        json(env, &session::filter_problems(&search))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String searchIn(String folder)`: the beginning of a search for what is
/// in a folder, or null when its name cannot be written in a search.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_searchIn<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    folder: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        let folder = folder.try_to_string(env)?;
        match anything_core::query::search_in(&folder) {
            Some(search) => Ok(JString::from_str(env, search)?),
            None => Ok(JString::null()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String planMove(long handle, String paths, String folder)`: what moving
/// them would do.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_planMove<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    paths: JString<'local>,
    folder: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let paths = strings(env, &paths)?;
        let folder = folder.try_to_string(env)?;
        json(env, &session.plan_move(&paths, &folder)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String carryOut(long handle, String answer, String volumes)`: makes the
/// move that was planned last. `volumes` are the places that have a bin.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_carryOut<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    answer: JString<'local>,
    volumes: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let answer = answer.try_to_string(env)?;
        let bin = Bin::new(&strings(env, &volumes)?);
        json(env, &session.carry_out(&answer, &bin)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String moveProgress(long handle)`: null when nothing is being moved.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_moveProgress<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        match session.move_progress() {
            Some(stand) => json(env, &stand),
            None => Ok(JString::null()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `void stopMoving(long handle)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_stopMoving<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    env.with_env(|_env| -> Result<(), Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        session.stop_moving();
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String takeBack(long handle, String volumes)`: null when there is no
/// move to take back.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_takeBack<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    volumes: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let bin = Bin::new(&strings(env, &volumes)?);
        match session.take_back(&bin)? {
            Some(back) => json(env, &back),
            None => Ok(JString::null()),
        }
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String delete(long handle, String paths, String volumes)`: puts them
/// into the bin.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_delete<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    paths: JString<'local>,
    volumes: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let paths = strings(env, &paths)?;
        let bin = Bin::new(&strings(env, &volumes)?);
        json(env, &session.delete(&paths, &bin))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String restore(long handle, String ids, String volumes)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_restore<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
    ids: JString<'local>,
    volumes: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        // SAFETY: see `session`.
        let session = unsafe { session(handle)? };
        let ids = strings(env, &ids)?;
        let bin = Bin::new(&strings(env, &volumes)?);
        json(env, &session.restore(&ids, &bin))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String bin(String volumes)`: what is in the bins of these volumes.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_bin<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    volumes: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        let bin = Bin::new(&strings(env, &volumes)?);
        json(env, &bin.list())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `int deleteForGood(String ids, String volumes)`: returns how many could
/// not be deleted.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_deleteForGood<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    ids: JString<'local>,
    volumes: JString<'local>,
) -> jint {
    env.with_env(|env| -> Result<jint, Failure> {
        let ids = strings(env, &ids)?;
        let bin = Bin::new(&strings(env, &volumes)?);
        Ok(bin.delete(&ids) as jint)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `int expireBin(String volumes)`: deletes for good what has been in the
/// bins for too long, and returns how many that were.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_expireBin<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    volumes: JString<'local>,
) -> jint {
    env.with_env(|env| -> Result<jint, Failure> {
        let bin = Bin::new(&strings(env, &volumes)?);
        Ok(bin.expire() as jint)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `String version()`: the version of this library.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_prashp_anything_engine_Native_version<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<JString<'local>, Failure> {
        Ok(JString::from_str(env, env!("CARGO_PKG_VERSION"))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}
