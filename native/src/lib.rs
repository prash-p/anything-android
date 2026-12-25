//! The engine of Anything for the Android app.
//!
//! [`session`] is the engine as the app sees it, in plain Rust; [`jni`] is
//! what the JVM calls. The search engine itself is `anything-core`, the
//! same one the desktop programs use.

pub mod jni;
pub mod reader;
pub mod session;
