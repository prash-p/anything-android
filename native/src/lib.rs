//! The engine of Anything for the Android app.
//!
//! [`session`] is the engine as the app sees it, in plain Rust; [`jni`] is
//! what the JVM calls. The search engine itself is `anything-core`, the
//! same one the desktop programs use.

pub mod jni;
pub mod moves;
pub mod reader;
pub mod session;
pub mod trash;

/// The program that documents are read in (`worker.rs`) is nothing but a
/// call of this. Does not return.
#[unsafe(no_mangle)]
pub extern "C" fn anything_worker_main() {
    anything_core::worker::run()
}
