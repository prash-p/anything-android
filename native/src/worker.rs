//! The program that documents are read in, next to the app and not inside
//! it: a parser that breaks over a file, or never comes to an end, takes
//! this process with it and nothing else (see `anything_core::worker`).
//!
//! On the desktop the program starts itself a second time for this. An app
//! has no program to start, but it may bring one along among its libraries,
//! where Android lets it be run from; that is why it is called
//! `libanything_worker.so` there. All it does is to load the engine that is
//! next to it and to be its worker, so the parsers are in the app once.

#[cfg(unix)]
fn main() {
    let failure = serve();
    eprintln!("anything-worker: {failure}");
    std::process::exit(1);
}

/// Be the engine's worker. Returns only if that is not possible, and why.
#[cfg(unix)]
fn serve() -> String {
    use std::env::consts::{DLL_PREFIX, DLL_SUFFIX};
    use std::ffi::{CStr, CString};
    use std::os::unix::ffi::OsStrExt;

    let library = match std::env::current_exe() {
        Ok(exe) => exe.with_file_name(format!("{DLL_PREFIX}anything_android{DLL_SUFFIX}")),
        Err(e) => return format!("cannot tell where it is: {e}"),
    };
    let Ok(library) = CString::new(library.as_os_str().as_bytes()) else {
        return "it is in a folder with an impossible name".into();
    };
    // SAFETY: `library` and the name of the function are strings that end
    // in a zero. The library is the engine this program was built with, in
    // which `anything_worker_main` is the function that is called here.
    unsafe {
        let engine = libc::dlopen(library.as_ptr(), libc::RTLD_NOW);
        if !engine.is_null() {
            let main = libc::dlsym(engine, c"anything_worker_main".as_ptr());
            if !main.is_null() {
                let main: extern "C" fn() = std::mem::transmute(main);
                main();
            }
        }
        let why = libc::dlerror();
        if why.is_null() {
            "the engine has no worker".into()
        } else {
            CStr::from_ptr(why).to_string_lossy().into_owned()
        }
    }
}

/// Only for tests on a computer: there the engine finds that nobody
/// answers, and reads documents itself.
#[cfg(not(unix))]
fn main() {
    std::process::exit(1);
}
