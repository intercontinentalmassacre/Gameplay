#![cfg(target_os = "linux")]

use std::fs;
use std::os::unix::fs::PermissionsExt;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant};

use buran::bnl::{self, Mode, Options};

static SEQUENCE: AtomicU64 = AtomicU64::new(0);

#[test]
fn xwayland_requires_private_socket_directory_and_cleans_failed_exec() {
    let fixture = Fixture::new();
    let session = fixture.session();
    let missing = fixture.root.join("missing-loader");
    fs::set_permissions(&session, fs::Permissions::from_mode(0o755)).unwrap();
    assert_eq!(
        bnl::xwayland(&session, &missing, &fixture.root)
            .unwrap_err()
            .kind(),
        std::io::ErrorKind::InvalidData
    );
    fs::set_permissions(&session, fs::Permissions::from_mode(0o700)).unwrap();
    assert_eq!(
        bnl::xwayland(&session, &missing, &fixture.root)
            .unwrap_err()
            .kind(),
        std::io::ErrorKind::NotFound
    );
    assert!(!session.join("x11.sock").exists());
}

struct Fixture {
    root: PathBuf,
    native: PathBuf,
}

impl Fixture {
    fn new() -> Self {
        let root = std::env::temp_dir().join(format!(
            "bnl-test-{}-{}",
            std::process::id(),
            SEQUENCE.fetch_add(1, Ordering::Relaxed)
        ));
        let _ = fs::remove_dir_all(&root);
        fs::create_dir_all(&root).unwrap();
        let native = root.join("native");
        fs::create_dir_all(&native).unwrap();
        let sources = Path::new(env!("CARGO_MANIFEST_DIR")).join("bnl");
        let cc = std::env::var("CC").unwrap_or_else(|_| "cc".to_owned());

        compile(
            &cc,
            &native,
            "libbnl_probe_glibc",
            &sources.join("bnl_probe.c"),
            true,
        );
        compile(
            &cc,
            &native,
            "libbnl_child_glibc",
            &sources.join("bnl_child.c"),
            true,
        );
        compile(
            &cc,
            &native,
            "libbnl_probe_bionic",
            &sources.join("bnl_probe.c"),
            false,
        );
        compile(
            &cc,
            &native,
            "libbnl_child_bionic",
            &sources.join("bnl_child.c"),
            false,
        );
        let status = Command::new(&cc)
            .arg("-O2")
            .arg("-Wall")
            .arg("-Wextra")
            .arg("-Werror")
            .arg("-fPIC")
            .arg("-shared")
            .arg("-Wl,-soname,libbnl_dso_host.so")
            .arg("-o")
            .arg(native.join("libbnl_dso_host.so"))
            .arg(sources.join("bnl_dso.c"))
            .status()
            .unwrap();
        assert!(status.success(), "could not build the control DSO");
        fs::copy(
            "/lib64/ld-linux-x86-64.so.2",
            native.join("libbnl_ld_host.so"),
        )
        .unwrap();
        Self { root, native }
    }

    fn session(&self) -> PathBuf {
        let session = self.root.join(format!(
            "session-{}",
            SEQUENCE.fetch_add(1, Ordering::Relaxed)
        ));
        fs::create_dir_all(&session).unwrap();
        session
    }

    fn options(&self, mode: Mode, session: &Path, token: &str) -> Options {
        let (loader, probe, child) = match mode {
            Mode::Glibc => (
                self.native.join("libbnl_ld_host.so"),
                self.native.join("libbnl_probe_glibc"),
                self.native.join("libbnl_child_glibc"),
            ),
            Mode::Bionic => (
                self.native.join("libbnl_probe_bionic"),
                self.native.join("libbnl_probe_bionic"),
                self.native.join("libbnl_child_bionic"),
            ),
        };
        Options {
            mode,
            session: session.to_path_buf(),
            native_dir: self.native.clone(),
            loader,
            probe,
            child,
            dso: self.native.join("libbnl_dso_host.so"),
            resource: session.join("resource.txt"),
            token: token.to_owned(),
            timeout: Duration::from_secs(10),
            ready_timeout: Duration::from_secs(5),
            test_env: Vec::new(),
            watch_stdin: false,
        }
    }
}

impl Drop for Fixture {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.root);
    }
}

fn compile(cc: &str, native: &Path, name: &str, source: &Path, relative_interpreter: bool) {
    let mut command = Command::new(cc);
    command
        .arg("-O2")
        .arg("-Wall")
        .arg("-Wextra")
        .arg("-Werror")
        .arg("-pthread")
        .arg("-o")
        .arg(native.join(name))
        .arg(source)
        .arg("-ldl");
    if relative_interpreter {
        command
            .arg("-Wl,--dynamic-linker=libbnl_ld_host.so")
            .arg("-Wl,-rpath,$ORIGIN");
    }
    let status = command.status().unwrap();
    assert!(status.success(), "could not build {name}");
}

fn resource(session: &Path, token: &str) {
    fs::write(
        session.join("resource.txt"),
        format!("BNL_RESOURCE={token}\n"),
    )
    .unwrap();
}

fn report(session: &Path) -> String {
    fs::read_to_string(session.join("report.json")).unwrap_or_default()
}

fn clean_run(fixture: &Fixture, mode: Mode) -> (PathBuf, bnl::RunResult) {
    let session = fixture.session();
    let token = "testtoken";
    resource(&session, token);
    let result = bnl::run(fixture.options(mode, &session, token));
    (session, result)
}

#[test]
fn glibc_success_and_rerun() {
    let fixture = Fixture::new();
    let (session, first) = clean_run(&fixture, Mode::Glibc);
    assert!(first.ok, "{}", report(&session));
    let text = report(&session);
    assert!(text.contains("\"mode\": \"glibc\""), "{text}");
    assert!(text.contains("tracer=0"), "{text}");
    assert!(text.contains("\"name\": \"child_result\""), "{text}");
    assert!(text.contains("code=7"), "{text}");
    assert!(text.contains("\"ok\": true"), "{text}");

    let second = bnl::run(fixture.options(Mode::Glibc, &session, "testtoken"));
    assert!(second.ok, "rerun failed: {}", report(&session));
}

#[test]
fn bionic_control_probe_succeeds() {
    let fixture = Fixture::new();
    let (session, result) = clean_run(&fixture, Mode::Bionic);
    assert!(result.ok, "{}", report(&session));
    assert!(report(&session).contains("\"mode\": \"bionic\""));
}

#[test]
fn missing_probe_fails_without_fallback() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.probe = fixture.native.join("missing-probe");
    let result = bnl::run(options);
    assert!(!result.ok);
    let text = report(&session);
    assert!(text.contains("\"name\": \"launch\""), "{text}");
    assert!(text.contains("\"errno\": 2"), "{text}");
    assert!(!text.contains("\"ok\": true"), "{text}");
}

#[test]
fn missing_child_reports_spawn_errno() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.test_env = vec![(
        "BNL_TEST_CHILD_OVERRIDE".to_owned(),
        fixture
            .native
            .join("missing-child")
            .to_string_lossy()
            .into_owned(),
    )];
    let result = bnl::run(options);
    assert!(!result.ok);
    let text = report(&session);
    assert!(text.contains("\"name\": \"spawn\""), "{text}");
    assert!(text.contains("\"status\": \"fail\""), "{text}");
    assert!(text.contains("\"errno\": 2"), "{text}");
}

#[test]
fn wrong_architecture_is_rejected_before_exec() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let fake = fixture.native.join("wrong-arch-probe");
    fs::copy(fixture.native.join("libbnl_probe_glibc"), &fake).unwrap();
    let mut bytes = fs::read(&fake).unwrap();
    bytes[18] = 0xB7; // AArch64 on an x86-64 test host
    bytes[19] = 0;
    fs::write(&fake, bytes).unwrap();
    use std::os::unix::fs::PermissionsExt;
    fs::set_permissions(&fake, fs::Permissions::from_mode(0o755)).unwrap();
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.probe = fake;
    let result = bnl::run(options);
    assert!(!result.ok);
    let text = report(&session);
    assert!(text.contains("ELF machine 183, expected 62"), "{text}");
    assert!(text.contains("\"name\": \"launch\""), "{text}");
}

#[test]
fn non_elf_probe_is_rejected_before_exec() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let fake = fixture.native.join("fake-probe");
    fs::write(&fake, b"not an elf").unwrap();
    use std::os::unix::fs::PermissionsExt;
    fs::set_permissions(&fake, fs::Permissions::from_mode(0o755)).unwrap();
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.probe = fake;
    let result = bnl::run(options);
    assert!(!result.ok);
    assert!(report(&session).contains("not an ELF file"));
}

#[test]
fn nonzero_child_exit_is_reported() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.test_env = vec![("BNL_TEST_CHILD_EXIT".to_owned(), "9".to_owned())];
    let result = bnl::run(options);
    assert!(!result.ok);
    let text = report(&session);
    assert!(text.contains("\"name\": \"child_result\""), "{text}");
    assert!(text.contains("code=9"), "{text}");
}

#[test]
fn child_signal_is_reported() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.test_env = vec![("BNL_TEST_CHILD_SIGNAL".to_owned(), "1".to_owned())];
    let result = bnl::run(options);
    assert!(!result.ok);
    let text = report(&session);
    assert!(text.contains("\"name\": \"child_result\""), "{text}");
    assert!(text.contains("signal=6"), "{text}");
}

#[test]
fn timeout_kills_the_session() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.timeout = Duration::from_millis(600);
    options.ready_timeout = Duration::from_millis(600);
    options.test_env = vec![("BNL_TEST_HOLD_MS".to_owned(), "5000".to_owned())];
    let result = bnl::run(options);
    assert!(!result.ok);
    let text = report(&session);
    assert!(text.contains("\"timedOut\": true"), "{text}");
    assert!(text.contains("\"name\": \"timeout\""), "{text}");
}

#[test]
fn flooded_output_is_drained() {
    let fixture = Fixture::new();
    let session = fixture.session();
    resource(&session, "testtoken");
    let mut options = fixture.options(Mode::Glibc, &session, "testtoken");
    options.test_env = vec![("BNL_TEST_FLOOD".to_owned(), "1000000".to_owned())];
    let result = bnl::run(options);
    assert!(result.ok, "{}", report(&session));
    let stdout = fs::read_to_string(session.join("stdout.txt")).unwrap();
    assert!(
        stdout.len() >= 1_000_000,
        "stdout was truncated at {}",
        stdout.len()
    );
}

#[test]
fn manager_death_stops_the_probe_and_child() {
    manager_disconnect(false);
}

#[test]
fn manager_pipe_cancels_and_releases_the_session() {
    manager_disconnect(true);
}

fn manager_disconnect(close_pipe: bool) {
    let fixture = Fixture::new();
    let session = fixture.session();
    let token = "managerdeathtoken";
    resource(&session, token);
    let ready = session.join("child.ready");
    let binary = env!("CARGO_BIN_EXE_buran");
    let mut child = Command::new(binary)
        .arg("bnl-run")
        .arg("glibc")
        .arg(&session)
        .arg(&fixture.native)
        .arg(fixture.native.join("libbnl_ld_host.so"))
        .arg(fixture.native.join("libbnl_probe_glibc"))
        .arg(fixture.native.join("libbnl_child_glibc"))
        .arg(fixture.native.join("libbnl_dso_host.so"))
        .arg(session.join("resource.txt"))
        .arg(token)
        .arg("30000")
        .arg("10000")
        .env("BNL_TEST_CHILD_HOLD_MS", "10000")
        .env("BNL_TEST_CHILD_READY_FILE", &ready)
        .stdin(if close_pipe {
            Stdio::piped()
        } else {
            Stdio::null()
        })
        .envs(close_pipe.then_some(("BNL_WATCH_STDIN", "1")))
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .spawn()
        .unwrap();

    let deadline = Instant::now() + Duration::from_secs(10);
    while !ready.is_file() && Instant::now() < deadline {
        std::thread::sleep(Duration::from_millis(50));
    }
    assert!(ready.is_file(), "the child never reached its test marker");
    if close_pipe {
        drop(child.stdin.take());
    } else {
        child.kill().unwrap();
    }
    child.wait().unwrap();

    let deadline = Instant::now() + Duration::from_secs(3);
    while Instant::now() < deadline && any_process_contains(token.as_bytes()) {
        std::thread::sleep(Duration::from_millis(50));
    }
    let remaining = processes_containing(token.as_bytes());
    assert!(remaining.is_empty(), "token still present in {remaining:?}");
    if close_pipe {
        assert!(
            fs::read_to_string(session.join("report.json"))
                .unwrap()
                .contains("\"cancelled\": true")
        );
        assert!(bnl::run(fixture.options(Mode::Glibc, &session, token)).ok);
    }
}

#[test]
fn busy_session_rejects_a_second_run() {
    let fixture = Fixture::new();
    let session = fixture.session();
    let token = "busytoken";
    resource(&session, token);
    let ready = session.join("child.ready");
    let binary = env!("CARGO_BIN_EXE_buran");
    let mut child = Command::new(binary)
        .arg("bnl-run")
        .arg("glibc")
        .arg(&session)
        .arg(&fixture.native)
        .arg(fixture.native.join("libbnl_ld_host.so"))
        .arg(fixture.native.join("libbnl_probe_glibc"))
        .arg(fixture.native.join("libbnl_child_glibc"))
        .arg(fixture.native.join("libbnl_dso_host.so"))
        .arg(session.join("resource.txt"))
        .arg(token)
        .arg("30000")
        .arg("10000")
        .env("BNL_TEST_CHILD_HOLD_MS", "10000")
        .env("BNL_TEST_CHILD_READY_FILE", &ready)
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .spawn()
        .unwrap();
    let deadline = Instant::now() + Duration::from_secs(10);
    while !ready.is_file() && Instant::now() < deadline {
        std::thread::sleep(Duration::from_millis(50));
    }
    assert!(ready.is_file());
    let second = bnl::run(fixture.options(Mode::Glibc, &session, token));
    assert!(!second.ok);
    assert!(
        second.message.contains("already running"),
        "{}",
        second.message
    );
    child.kill().unwrap();
    child.wait().unwrap();
    let deadline = Instant::now() + Duration::from_secs(3);
    while Instant::now() < deadline && any_process_contains(token.as_bytes()) {
        std::thread::sleep(Duration::from_millis(50));
    }
}

fn any_process_contains(needle: &[u8]) -> bool {
    !processes_containing(needle).is_empty()
}

fn processes_containing(needle: &[u8]) -> Vec<i32> {
    let mut found = Vec::new();
    let Ok(entries) = fs::read_dir("/proc") else {
        return found;
    };
    for entry in entries.flatten() {
        let Ok(pid) = entry.file_name().to_string_lossy().parse::<i32>() else {
            continue;
        };
        if pid == std::process::id() as i32 {
            continue;
        }
        for name in ["cmdline", "environ"] {
            let path = entry.path().join(name);
            let Ok(bytes) = fs::read(path) else {
                continue;
            };
            if bytes.windows(needle.len()).any(|window| window == needle) {
                found.push(pid);
                break;
            }
        }
    }
    found
}

#[test]
fn describe_reports_the_elf_contract_without_executing() {
    let current = std::env::current_exe().unwrap();
    let described = bnl::describe(&current).unwrap();
    assert!(described.contains("machine="), "{described}");
    assert!(described.contains("type="), "{described}");
    assert!(described.contains("executable=yes"), "{described}");

    let missing = std::env::temp_dir().join("bnl-describe-missing");
    assert!(bnl::describe(&missing).is_err());

    let text = std::env::temp_dir().join(format!("bnl-describe-{}", std::process::id()));
    fs::write(&text, b"not an elf").unwrap();
    assert_eq!(
        bnl::describe(&text).unwrap_err().kind(),
        std::io::ErrorKind::InvalidData
    );
    let _ = fs::remove_file(&text);
}

#[test]
fn xkbcomp_wrapper_runs_the_rootfs_compiler_through_the_loader() {
    let wrapper = bnl::xkbcomp_wrapper(
        Path::new("/data/app/lib/libbnl_ld.so"),
        Path::new("/data/user/0/app/files/bnl/session"),
        Path::new("/data/user/0/app/files/gamescope-runtime/rootfs"),
    );
    assert!(wrapper.starts_with("#!/system/bin/sh\nexec \"/data/app/lib/libbnl_ld.so\""));
    assert!(wrapper.contains("--library-path"));
    assert!(wrapper.contains(
        "/data/user/0/app/files/bnl/session:/data/user/0/app/files/gamescope-runtime/rootfs/usr/lib"
    ));
    assert!(wrapper.contains("/data/user/0/app/files/gamescope-runtime/rootfs/usr/bin/xkbcomp"));
}

#[test]
fn xkb_bindir_is_patched_to_the_session_wrapper() {
    let mut image = b"junk /usr/bin\0 pad /usr/share/X11/xkb\0 tail".to_vec();
    assert!(bnl::patch_xkb_bin_directory(&mut image));
    assert!(image.windows(8).any(|window| window == b"./bnlbin"));
    assert!(!image.windows(8).any(|window| window == b"/usr/bin"));
    assert!(!bnl::patch_xkb_bin_directory(&mut image));
    let mut without_data = b"/usr/bin\0 no xkb data here".to_vec();
    assert!(!bnl::patch_xkb_bin_directory(&mut without_data));
}
