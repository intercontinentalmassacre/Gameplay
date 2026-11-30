//! BNL stage-1 supervisor.
//!
//! One foreground session owns exactly one probe process and its direct child.
//! The probe is started through the packaged loader (glibc) or directly
//! (Bionic), receives a private Unix socket, and reports every stage back to
//! this process. No PRoot or other tracer participates.

use sha2::{Digest, Sha256};
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read};
use std::os::fd::{AsRawFd, FromRawFd};
use std::os::unix::fs::{PermissionsExt, symlink};
use std::os::unix::net::UnixListener;
use std::os::unix::process::{CommandExt, ExitStatusExt};
use std::path::{Path, PathBuf};
use std::process::{Command, ExitStatus, Stdio};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

const CHILD_EXIT: i32 = 7;
const TAIL_BYTES: u64 = 8192;
/// Xwayland 24.1.13 keeps the keymap compiler directory in these strings.
const XKB_BIN_DIRECTORY: &[u8] = b"/usr/bin\0";
const XKB_BIN_PATCH: &[u8] = b"./bnlbin\0";
const XKB_DATA_DIRECTORY: &[u8] = b"/usr/share/X11/xkb";

/// Diagnostic only: Xwayland inherits one private listener instead of opening /tmp sockets.
pub fn xwayland(session: &Path, loader: &Path, runtime: &Path) -> io::Result<()> {
    if [session, loader, runtime]
        .iter()
        .any(|path| !path.is_absolute())
        || !session.is_dir()
        || session.metadata()?.permissions().mode() & 0o777 != 0o700
    {
        return Err(invalid(
            "Xwayland requires absolute paths and a private session directory",
        ));
    }
    // Device diagnostics: reproduce wlroots-style arguments outside Gamescope.
    // Tokens are comma separated, and a token without a leading dash gets one
    // so device instrumentation arguments never start with '-'.
    let extra: Vec<String> = std::env::var("BNL_XWAYLAND_EXTRA")
        .unwrap_or_default()
        .split(',')
        .filter(|token| !token.is_empty())
        .map(|token| {
            if token.starts_with('-') {
                token.to_string()
            } else {
                format!("-{token}")
            }
        })
        .collect();
    let second_listener = std::env::var("BNL_XWAYLAND_SECOND")
        .ok()
        .filter(|value| value == "1")
        .map(|_| UnixListener::bind(session.join("x11b.sock")))
        .transpose()?;
    let binary = stage_xwayland(session, loader, runtime)?;
    let socket = session.join("x11.sock");
    let listener = UnixListener::bind(&socket)?;
    let fd = listener.as_raw_fd();
    // SAFETY: the listener owns this descriptor for the rest of the function;
    // only this controlled listener is intentionally inherited across exec.
    if unsafe { libc::fcntl(fd, libc::F_SETFD, 0) } < 0 {
        let error = io::Error::last_os_error();
        let _ = fs::remove_file(socket);
        return Err(error);
    }
    let mut command = Command::new(loader);
    command
        .env_clear()
        .env("LANG", "C")
        .env("XDG_RUNTIME_DIR", session)
        .env("WAYLAND_DISPLAY", "wayland-0")
        .env("TMPDIR", session)
        .current_dir(session)
        .arg("--library-path")
        .arg(env_library_path(session, &runtime.join("usr/lib")))
        .arg("--inhibit-cache")
        .arg(&binary)
        .args([
            ":99",
            "-rootless",
            "-shm",
            "-nolock",
            "-listenfd",
            &fd.to_string(),
            "-displayfd",
            "1",
            "-auth",
        ])
        .arg(session.join("Xauthority"))
        .arg("-xkbdir")
        .arg(runtime.join("usr/share/X11/xkb"));
    if let Some(listener) = &second_listener {
        let second_fd = listener.as_raw_fd();
        // SAFETY: the listener lives until exec and only this descriptor is shared.
        if unsafe { libc::fcntl(second_fd, libc::F_SETFD, 0) } < 0 {
            let error = io::Error::last_os_error();
            let _ = fs::remove_file(&socket);
            return Err(error);
        }
        command.arg("-listenfd").arg(second_fd.to_string());
    }
    if !extra.is_empty() {
        command.args(&extra);
    }
    let error = command.exec();
    let _ = fs::remove_file(socket);
    Err(error)
}

/// Copies Xwayland into the session with a relocatable keymap compiler path.
///
/// The compiled-in `XKB_BINDIR` points at `/usr/bin`, which Android does not have.
/// Replacing it keeps the rest of the 24.1.13 binary untouched while letting a
/// per-session `xkbcomp` wrapper run the rootfs compiler through our loader.
fn stage_xwayland(session: &Path, loader: &Path, runtime: &Path) -> io::Result<PathBuf> {
    let mut bytes = fs::read(runtime.join("usr/bin/Xwayland"))?;
    if !patch_xkb_bin_directory(&mut bytes) {
        return Err(invalid(
            "Xwayland does not expose the expected XKB_BINDIR string",
        ));
    }
    let directory = session.join("bnlbin");
    fs::create_dir_all(&directory)?;
    fs::set_permissions(&directory, fs::Permissions::from_mode(0o755))?;
    let wrapper = directory.join("xkbcomp");
    fs::write(&wrapper, xkbcomp_wrapper(loader, session, runtime))?;
    fs::set_permissions(&wrapper, fs::Permissions::from_mode(0o755))?;
    let binary = session.join("Xwayland");
    fs::write(&binary, bytes)?;
    fs::set_permissions(&binary, fs::Permissions::from_mode(0o755))?;
    Ok(binary)
}

/// Rewrites the compiled-in `XKB_BINDIR` of a Xwayland image in place.
pub fn patch_xkb_bin_directory(bytes: &mut [u8]) -> bool {
    let Some(data) = find_bytes(bytes, XKB_DATA_DIRECTORY) else {
        return false;
    };
    let begin = data.saturating_sub(256);
    let Some(offset) = (begin..data)
        .rev()
        .find(|index| bytes[*index..].starts_with(XKB_BIN_DIRECTORY))
    else {
        return false;
    };
    bytes[offset..offset + XKB_BIN_PATCH.len()].copy_from_slice(XKB_BIN_PATCH);
    true
}

fn find_bytes(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    haystack
        .windows(needle.len())
        .position(|window| window == needle)
}

/// The `xkbcomp` wrapper the patched Xwayland runs from its session directory.
pub fn xkbcomp_wrapper(loader: &Path, session: &Path, runtime: &Path) -> String {
    format!(
        "#!/system/bin/sh\nexec \"{}\" --library-path \"{}\" \"{}\" \"$@\"\n",
        loader.display(),
        env_library_path(session, &runtime.join("usr/lib")),
        runtime.join("usr/bin/xkbcomp").display(),
    )
}

fn env_library_path(first: &Path, second: &Path) -> String {
    format!("{}:{}", first.display(), second.display())
}

/// Runs one external component under BNL supervision.
///
/// The component keeps its own implementation; the loader verifies the artifact
/// contract (absolute path, ELF ABI, optional SHA-256), starts it in a scrubbed
/// environment inside the session directory and reports what happened.
pub fn component(artifact: &Path, arguments: &[std::ffi::OsString]) -> io::Result<String> {
    if !artifact.is_absolute() || !artifact.is_file() {
        return Err(invalid("component requires an absolute artifact path"));
    }
    let info = elf_info(artifact)?;
    let abi = match info.interpreter() {
        Some(interpreter) if interpreter.contains("linker64") => "bionic",
        Some(_) => "glibc",
        None => "static",
    };
    if let Ok(expected) = std::env::var("BNL_COMPONENT_ABI")
        && expected != abi
    {
        return Err(invalid("component ABI does not match the artifact"));
    }
    if let Ok(expected) = std::env::var("BNL_COMPONENT_SHA256") {
        let mut hasher = Sha256::new();
        hasher.update(fs::read(artifact)?);
        let actual = hasher
            .finalize()
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect::<String>();
        if actual != expected.to_ascii_lowercase() {
            return Err(invalid("component digest does not match the artifact"));
        }
    }

    let mut command = Command::new(artifact);
    command.args(arguments).env_clear();
    for name in [
        "PATH",
        "LANG",
        "TMPDIR",
        "XDG_RUNTIME_DIR",
        // Steam bootstrap: non-secret host wiring it requires explicitly.
        "HOME",
        "Steam3Master",
        "SteamClientService",
    ] {
        if let Ok(value) = std::env::var(name) {
            command.env(name, value);
        }
    }
    for (name, value) in std::env::vars() {
        if let Some(suffix) = name.strip_prefix("BNL_PASS_")
            && !suffix.is_empty()
        {
            command.env(suffix, value);
        }
    }
    if let Ok(session) = std::env::var("BNL_SESSION") {
        let directory = PathBuf::from(session);
        if !directory.is_absolute() {
            return Err(invalid("BNL_SESSION must be absolute"));
        }
        command.current_dir(directory);
    }

    let mut child = command
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()?;
    let timeout = std::env::var("BNL_COMPONENT_TIMEOUT_MS")
        .ok()
        .and_then(|value| value.parse::<u64>().ok())
        .map(Duration::from_millis)
        .unwrap_or(Duration::from_secs(20));
    let started = Instant::now();
    let status = loop {
        if let Some(status) = child.try_wait()? {
            break Some(status);
        }
        if started.elapsed() >= timeout {
            let _ = child.kill();
            let _ = child.wait();
            break None;
        }
        std::thread::sleep(Duration::from_millis(50));
    };
    let stdout = child
        .stdout
        .take()
        .map(|mut pipe| {
            let mut text = String::new();
            let _ = pipe.read_to_string(&mut text);
            text
        })
        .unwrap_or_default();
    let stderr = child
        .stderr
        .take()
        .map(|mut pipe| {
            let mut text = String::new();
            let _ = pipe.read_to_string(&mut text);
            text
        })
        .unwrap_or_default();
    let exit = match status.and_then(|value| value.code()) {
        Some(code) => code.to_string(),
        None => "timeout-or-signal".to_string(),
    };
    Ok(format!(
        "path={}\nabi={}\nexit={}\nstdout={}\nstderr={}",
        artifact.display(),
        abi,
        exit,
        stdout.trim_end(),
        stderr.trim_end(),
    ))
}

/// Reports the ELF facts a BNL launch validates, without executing anything.
pub fn describe(path: &Path) -> io::Result<String> {
    let info = elf_info(path)?;
    let executable = path.metadata()?.permissions().mode() & 0o111 != 0;
    Ok(format!(
        "path={}\nmachine={} ({})\ntype={} ({})\ninterp={}\nexecutable={}",
        path.display(),
        info.machine,
        machine_name(info.machine),
        info.kind,
        kind_name(info.kind),
        info.interpreter().unwrap_or("none"),
        if executable { "yes" } else { "no" },
    ))
}

fn machine_name(machine: u16) -> &'static str {
    match machine {
        3 => "i386",
        40 => "arm",
        62 => "x86_64",
        183 => "aarch64",
        _ => "unknown",
    }
}

fn kind_name(kind: u16) -> &'static str {
    match kind {
        1 => "REL",
        2 => "EXEC",
        3 => "DYN",
        4 => "CORE",
        _ => "unknown",
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Bionic,
    Glibc,
}

impl Mode {
    pub fn parse(value: &str) -> io::Result<Self> {
        match value {
            "bionic" => Ok(Self::Bionic),
            "glibc" => Ok(Self::Glibc),
            _ => Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "expected bionic or glibc",
            )),
        }
    }

    fn name(self) -> &'static str {
        match self {
            Self::Bionic => "bionic",
            Self::Glibc => "glibc",
        }
    }
}

pub struct Options {
    pub mode: Mode,
    pub session: PathBuf,
    pub native_dir: PathBuf,
    pub loader: PathBuf,
    pub probe: PathBuf,
    pub child: PathBuf,
    pub dso: PathBuf,
    pub resource: PathBuf,
    pub token: String,
    pub timeout: Duration,
    pub ready_timeout: Duration,
    pub watch_stdin: bool,
    pub test_env: Vec<(String, String)>,
}

pub struct RunResult {
    pub ok: bool,
    pub report: PathBuf,
    pub message: String,
}

#[derive(Clone, Debug)]
struct Stage {
    name: String,
    status: String,
    duration_ms: u64,
    errno: Option<i32>,
    detail: String,
}

#[derive(Clone, Debug)]
struct ElfInfo {
    machine: u16,
    kind: u16,
    interp: Option<String>,
}

impl ElfInfo {
    fn interpreter(&self) -> Option<&str> {
        self.interp.as_deref()
    }
}

struct Report {
    mode: Mode,
    session_id: String,
    session: PathBuf,
    native_dir: PathBuf,
    executable: PathBuf,
    interpreter: Option<String>,
    argv: Vec<String>,
    pid: Option<i32>,
    stages: Vec<Stage>,
    status: Option<ExitStatus>,
    timed_out: bool,
    cancelled: bool,
    control_lost: bool,
    error: Option<String>,
    started_ms: u128,
    duration_ms: u128,
}

impl Report {
    fn new(options: &Options) -> Self {
        let session_id = options
            .session
            .file_name()
            .map(|name| name.to_string_lossy().into_owned())
            .unwrap_or_else(|| "unknown".to_owned());
        Self {
            mode: options.mode,
            session_id,
            session: options.session.clone(),
            native_dir: options.native_dir.clone(),
            executable: options.probe.clone(),
            interpreter: None,
            argv: Vec::new(),
            pid: None,
            stages: Vec::new(),
            status: None,
            timed_out: false,
            cancelled: false,
            control_lost: false,
            error: None,
            started_ms: unix_ms(),
            duration_ms: 0,
        }
    }

    fn stage(&mut self, name: &str, status: &str, errno: Option<i32>, detail: impl Into<String>) {
        self.stages.push(Stage {
            name: name.to_owned(),
            status: status.to_owned(),
            duration_ms: 0,
            errno,
            detail: detail.into(),
        });
    }

    fn failed_stage(&self) -> Option<&Stage> {
        self.stages.iter().find(|stage| stage.status == "fail")
    }

    fn has_stage(&self, name: &str, status: &str) -> bool {
        self.stages
            .iter()
            .any(|stage| stage.name == name && stage.status == status)
    }

    fn success(&self) -> bool {
        self.error.is_none()
            && !self.timed_out
            && !self.cancelled
            && !self.control_lost
            && self.failed_stage().is_none()
            && self.has_stage("ready", "ok")
            && self.has_stage("dlopen", "ok")
            && self.has_stage("thread", "ok")
            && self.has_stage("resource", "ok")
            && self.has_stage("ipc", "ok")
            && self.has_stage("exit", "ok")
            && self.stages.iter().any(|stage| {
                stage.name == "child_result"
                    && stage.status == "ok"
                    && stage.detail.contains("code=7")
            })
            && self.status.and_then(|status| status.code()) == Some(0)
    }
}

pub fn run(options: Options) -> RunResult {
    let mut report = Report::new(&options);
    let report_path = options.session.join("report.json");
    let mut session_lock = None;
    let run = (|| -> io::Result<()> {
        if !options.session.is_absolute()
            || !options.native_dir.is_absolute()
            || !options.loader.is_absolute()
            || !options.probe.is_absolute()
            || !options.child.is_absolute()
            || !options.dso.is_absolute()
            || !options.resource.is_absolute()
        {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "BNL paths must be absolute",
            ));
        }
        fs::create_dir_all(&options.session)?;
        let lock = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(false)
            .open(options.session.join(".buran.lock"))?;
        if let Err(error) = crate::lock_file(&lock, true) {
            if error.kind() == io::ErrorKind::WouldBlock {
                return Err(io::Error::new(
                    io::ErrorKind::WouldBlock,
                    "a BNL session is already running in this directory",
                ));
            }
            return Err(error);
        }
        session_lock = Some(lock);

        check_elf(&options.probe, options.mode, "probe")?;
        let child_elf = check_elf(&options.child, options.mode, "child")?;
        check_elf(&options.loader, options.mode, "loader")?;
        let dso_elf = elf_info(&options.dso)?;
        expect_machine(dso_elf.machine, "dso")?;
        if dso_elf.kind != 3 {
            return Err(invalid("the control DSO is not ET_DYN"));
        }
        if options.mode == Mode::Glibc && cfg!(target_os = "android") {
            let libc = options.native_dir.join("libbnl_libc.so");
            let libc_elf = elf_info(&libc).map_err(|error| {
                io::Error::new(error.kind(), format!("libbnl_libc.so: {error}"))
            })?;
            expect_machine(libc_elf.machine, "libbnl_libc.so")?;
        }
        if !options.resource.is_file() {
            return Err(io::Error::new(
                io::ErrorKind::NotFound,
                "the BNL resource file is missing",
            ));
        }
        if options.token.is_empty()
            || options.token.len() > 96
            || !options
                .token
                .bytes()
                .all(|byte| byte.is_ascii_alphanumeric() || byte == b'-' || byte == b'_')
        {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "invalid BNL session token",
            ));
        }

        if options.mode == Mode::Glibc {
            if let Some(interpreter) = child_elf.interpreter() {
                let name = Path::new(interpreter);
                if name.is_absolute() || name.components().count() != 1 {
                    return Err(io::Error::new(
                        io::ErrorKind::InvalidData,
                        "the glibc child interpreter must be a single relative file name",
                    ));
                }
                link(&options.session, interpreter, &options.loader)?;
                // libc.so.6 has DT_NEEDED=ld-linux-aarch64.so.1 and the probes
                // have DT_NEEDED=libc.so.6. Both names are aliases for files
                // that keep their real bytes in the APK native library dir.
                let packaged_libc = options.native_dir.join("libbnl_libc.so");
                if packaged_libc.is_file() {
                    link(&options.session, "libc.so.6", &packaged_libc)?;
                    link(&options.session, "ld-linux-aarch64.so.1", &options.loader)?;
                }
            } else {
                return Err(invalid("the glibc child has no PT_INTERP"));
            }
        }
        report.interpreter = child_elf.interpreter().map(str::to_owned);

        let token = options.token.clone();
        let mut sockets = [0; 2];
        // SAFETY: sockets points at two valid ints owned by this stack frame.
        if unsafe {
            libc::socketpair(
                libc::AF_UNIX,
                libc::SOCK_SEQPACKET | libc::SOCK_CLOEXEC,
                0,
                sockets.as_mut_ptr(),
            )
        } != 0
        {
            return Err(io::Error::last_os_error());
        }
        // The child end must survive exec. The parent owns the other end.
        // SAFETY: sockets[1] is a live descriptor.
        if unsafe { libc::fcntl(sockets[1], libc::F_SETFD, 0) } < 0 {
            let error = io::Error::last_os_error();
            close(sockets[0]);
            close(sockets[1]);
            return Err(error);
        }
        let mut control = unsafe { std::os::unix::net::UnixStream::from_raw_fd(sockets[0]) };
        control.set_read_timeout(Some(Duration::from_millis(100)))?;
        control.set_write_timeout(Some(Duration::from_millis(1000)))?;

        let library_path = env_library_path(&options.session, &options.native_dir);
        let mut command = if options.mode == Mode::Glibc {
            let mut command = Command::new(&options.loader);
            command
                .arg("--library-path")
                .arg(&library_path)
                .arg("--inhibit-cache")
                .arg(&options.probe);
            command
        } else {
            Command::new(&options.probe)
        };
        command
            .current_dir(&options.session)
            .env_clear()
            .env("BNL_CONTROL_FD", sockets[1].to_string())
            .env("BNL_MODE", options.mode.name())
            .env("BNL_SESSION_ID", &report.session_id)
            .env("BNL_SESSION_DIR", &options.session)
            .env("BNL_NATIVE_DIR", &options.native_dir)
            .env("BNL_DSO_PATH", &options.dso)
            .env("BNL_CHILD_PATH", &options.child)
            .env("BNL_RESOURCE_PATH", &options.resource)
            .env("BNL_CHILD_TOKEN", &token)
            .env("BNL_CHILD_MARKER", "bnl-stage1")
            .env("BNL_EXPECT_CHILD_EXIT", CHILD_EXIT.to_string())
            .env("TMPDIR", &options.session)
            .env("LANG", "C")
            .env("LC_ALL", "C")
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());
        if options.mode == Mode::Glibc {
            command.env("LD_LIBRARY_PATH", &library_path);
        }
        for (name, value) in &options.test_env {
            command.env(name, value);
        }
        report.argv = if options.mode == Mode::Glibc {
            vec![
                options.loader.to_string_lossy().into_owned(),
                "--library-path".to_owned(),
                library_path.clone(),
                "--inhibit-cache".to_owned(),
                options.probe.to_string_lossy().into_owned(),
            ]
        } else {
            vec![options.probe.to_string_lossy().into_owned()]
        };
        report.executable = PathBuf::from(&report.argv[0]);

        // SAFETY: the closure runs after fork and before exec. It only calls
        // async-signal-safe syscalls. A dedicated process group gives the
        // supervisor one bounded graph to stop, and PDEATHSIG covers a crash
        // of this supervisor itself.
        unsafe {
            command.pre_exec(|| {
                if libc::setpgid(0, 0) != 0 {
                    return Err(io::Error::last_os_error());
                }
                libc::prctl(libc::PR_SET_PDEATHSIG, libc::SIGKILL);
                if libc::getppid() == 1 {
                    libc::_exit(126);
                }
                Ok(())
            });
        }

        let mut child = match command.spawn() {
            Ok(child) => child,
            Err(error) => {
                close(sockets[1]);
                return Err(error);
            }
        };
        close(sockets[1]);
        report.pid = Some(child.id() as i32);
        let stdout_thread = drain(child.stdout.take(), options.session.join("stdout.txt"));
        let stderr_thread = drain(child.stderr.take(), options.session.join("stderr.txt"));

        let deadline = Instant::now() + options.timeout;
        let ready_deadline = Instant::now() + options.ready_timeout;
        let mut ready = false;
        let mut buffer = [0_u8; 8192];
        let mut last_control = Instant::now();
        loop {
            if options.watch_stdin && stdin_closed() {
                report.cancelled = true;
                report.stage("cancel", "fail", None, "manager closed the lifetime pipe");
                kill_group(child.id() as i32);
                report.status = Some(child.wait()?);
                break;
            }
            if let Some(status) = child.try_wait()? {
                report.status = Some(status);
                // Drain the final messages the probe wrote before exit.
                let grace = Instant::now() + Duration::from_millis(300);
                while Instant::now() < grace {
                    match control.read(&mut buffer) {
                        Ok(0) => break,
                        Ok(count) => record_line(&mut report, &buffer[..count]),
                        Err(error)
                            if error.kind() == io::ErrorKind::WouldBlock
                                || error.kind() == io::ErrorKind::TimedOut => {}
                        Err(_) => break,
                    }
                    std::thread::sleep(Duration::from_millis(10));
                }
                if report.failed_stage().is_none()
                    && !report.has_stage("exit", "ok")
                    && !report.control_lost
                {
                    report.stage("exit", "fail", None, "process exited before the exit stage");
                }
                break;
            }

            match control.read(&mut buffer) {
                Ok(0) => {
                    // A probe that reported its exit stage may close the socket
                    // just before this loop observes the process exit.
                    if !report.has_stage("exit", "ok") {
                        report.control_lost = true;
                    }
                }
                Ok(count) => {
                    last_control = Instant::now();
                    record_line(&mut report, &buffer[..count]);
                    if report.has_stage("ready", "ok") {
                        ready = true;
                    }
                }
                Err(error)
                    if error.kind() == io::ErrorKind::WouldBlock
                        || error.kind() == io::ErrorKind::TimedOut => {}
                Err(_) => {
                    report.control_lost = true;
                }
            }

            let now = Instant::now();
            if !ready && now >= ready_deadline {
                report.stage("ready", "fail", Some(libc::ETIMEDOUT), "readiness timeout");
                report.timed_out = true;
                kill_group(child.id() as i32);
                report.status = Some(child.wait()?);
                break;
            }
            if now >= deadline {
                report.stage("timeout", "fail", Some(libc::ETIMEDOUT), "session timeout");
                report.timed_out = true;
                kill_group(child.id() as i32);
                report.status = Some(child.wait()?);
                break;
            }
            if report.control_lost && last_control.elapsed() > Duration::from_secs(2) {
                report.stage("control", "fail", None, "control socket closed");
                kill_group(child.id() as i32);
                report.status = Some(child.wait()?);
                break;
            }
        }

        if report.status.is_none() {
            report.status = Some(child.wait()?);
        }
        if let Some(status) = report.status {
            if status.signal().is_some() {
                report.stage(
                    "exit",
                    "fail",
                    None,
                    format!("probe signal={}", status.signal().unwrap_or_default()),
                );
            } else if status.code() != Some(0) {
                report.stage(
                    "exit",
                    "fail",
                    None,
                    format!("probe code={}", status.code().unwrap_or(-1)),
                );
            }
        }
        let _ = stdout_thread.join();
        let _ = stderr_thread.join();
        Ok(())
    })();

    if let Err(error) = run {
        report.error = Some(error.to_string());
        report.stage("launch", "fail", error.raw_os_error(), error.to_string());
    }
    report.duration_ms = unix_ms().saturating_sub(report.started_ms);
    if report.failed_stage().is_none() && report.status.and_then(|status| status.code()) != Some(0)
    {
        report.stage(
            "exit",
            "fail",
            None,
            format!(
                "probe code={}",
                report.status.and_then(|status| status.code()).unwrap_or(-1)
            ),
        );
    }
    let ok = report.success();
    let message = if ok {
        format!(
            "{} probe completed in {} ms",
            report.mode.name(),
            report.duration_ms
        )
    } else {
        let detail = report
            .failed_stage()
            .map(|stage| format!("{}: {}", stage.name, stage.detail))
            .or_else(|| report.error.clone())
            .unwrap_or_else(|| "the BNL probe did not complete".to_owned());
        format!("{} probe failed: {detail}", report.mode.name())
    };
    if session_lock.is_some() {
        let _ = write_report(&report, &report_path);
    }
    RunResult {
        ok,
        report: report_path,
        message,
    }
}

fn stdin_closed() -> bool {
    let mut fd = libc::pollfd {
        fd: libc::STDIN_FILENO,
        events: 0,
        revents: 0,
    };
    // SAFETY: fd is a live stack object passed for a non-blocking check. The
    // manager owns the write end; no data is sent, only closure signals stop.
    let count = unsafe { libc::poll(&mut fd, 1, 0) };
    count > 0 && fd.revents & (libc::POLLHUP | libc::POLLERR | libc::POLLNVAL) != 0
}

fn close(fd: i32) {
    // SAFETY: callers only pass descriptors created above.
    unsafe {
        libc::close(fd);
    }
}

fn link(directory: &Path, name: &str, target: &Path) -> io::Result<()> {
    let path = directory.join(name);
    if fs::symlink_metadata(&path)
        .map(|metadata| metadata.file_type().is_symlink())
        .unwrap_or(false)
    {
        fs::remove_file(&path)?;
    } else if path.exists() {
        return Err(io::Error::new(
            io::ErrorKind::AlreadyExists,
            format!("the BNL link {name} is occupied"),
        ));
    }
    symlink(target, path)
}

fn kill_group(pid: i32) {
    if pid <= 0 {
        return;
    }
    // The child called setpgid(0, 0), so its PID is also the group ID. Linux
    // keeps that PGID reserved while any member remains, including after the
    // leader exits.
    // SAFETY: negative pid addresses the process group created above.
    unsafe {
        libc::kill(-pid, libc::SIGKILL);
    }
}

fn drain(source: Option<impl Read + Send + 'static>, path: PathBuf) -> std::thread::JoinHandle<()> {
    std::thread::spawn(move || {
        let Ok(mut source) = source.ok_or(()) else {
            return;
        };
        let Ok(mut destination) = File::create(path) else {
            return;
        };
        let _ = io::copy(&mut source, &mut destination);
    })
}

fn record_line(report: &mut Report, bytes: &[u8]) {
    let text = String::from_utf8_lossy(bytes);
    for line in text.lines() {
        if let Some(stage) = parse_stage(line) {
            report.stages.push(stage);
        }
    }
}

fn parse_stage(line: &str) -> Option<Stage> {
    let mut parts = line.splitn(5, '\t');
    let name = parts.next()?.trim();
    let status = parts.next()?.trim();
    if name.is_empty() || !matches!(status, "ok" | "fail") {
        return None;
    }
    let duration_ms = parts.next()?.trim().parse().unwrap_or(0);
    let errno = match parts.next()?.trim() {
        "-" | "" => None,
        value => value.parse().ok(),
    };
    let detail = parts.next().unwrap_or("").trim().to_owned();
    Some(Stage {
        name: name.to_owned(),
        status: status.to_owned(),
        duration_ms,
        errno,
        detail,
    })
}

fn check_elf(path: &Path, mode: Mode, role: &str) -> io::Result<ElfInfo> {
    let info = elf_info(path)?;
    expect_machine(info.machine, role)?;
    if info.kind != 2 && info.kind != 3 {
        return Err(invalid(&format!("{role} has an unsupported ELF type")));
    }
    if path.metadata()?.permissions().mode() & 0o111 == 0 {
        return Err(io::Error::new(
            io::ErrorKind::PermissionDenied,
            format!("{role} is not executable"),
        ));
    }
    if cfg!(target_os = "android") {
        match (mode, info.interpreter()) {
            (Mode::Glibc, Some(interpreter)) if role == "probe" || role == "child" => {
                if interpreter != "libbnl_ld.so" {
                    return Err(invalid(
                        "the glibc probe interpreter is not the packaged loader",
                    ));
                }
            }
            (Mode::Bionic, Some(interpreter)) if role == "probe" || role == "child" => {
                if interpreter != "/system/bin/linker64" {
                    return Err(invalid("the Bionic probe interpreter is not linker64"));
                }
            }
            (_, None) if role == "probe" || role == "child" => {
                return Err(invalid("the probe executable has no PT_INTERP"));
            }
            _ => {}
        }
    }
    Ok(info)
}

fn elf_info(path: &Path) -> io::Result<ElfInfo> {
    let mut file = File::open(path)?;
    let mut header = [0_u8; 64];
    let count = file.read(&mut header)?;
    if count < 4 || &header[..4] != b"\x7fELF" {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "not an ELF file",
        ));
    }
    if count < 64 {
        return Err(invalid("truncated ELF header"));
    }
    if header[4] != 2 || header[5] != 1 {
        return Err(invalid("expected a little-endian ELF64 file"));
    }
    let kind = u16::from_le_bytes([header[16], header[17]]);
    let machine = u16::from_le_bytes([header[18], header[19]]);
    let program_offset = u64::from_le_bytes(header[32..40].try_into().unwrap());
    let program_size = u16::from_le_bytes([header[54], header[55]]) as u64;
    let program_count = u16::from_le_bytes([header[56], header[57]]) as u64;
    if program_size < 56 {
        return Err(invalid("invalid ELF program header size"));
    }

    let mut interpreter = None;
    let mut program = vec![0_u8; program_size as usize];
    for index in 0..program_count {
        let offset = program_offset
            .checked_add(index.saturating_mul(program_size))
            .ok_or_else(|| invalid("ELF program header overflow"))?;
        use std::io::{Seek, SeekFrom};
        file.seek(SeekFrom::Start(offset))?;
        file.read_exact(&mut program)?;
        let kind = u32::from_le_bytes(program[0..4].try_into().unwrap());
        if kind != 3 {
            continue;
        }
        let data_offset = u64::from_le_bytes(program[8..16].try_into().unwrap());
        let data_size = u64::from_le_bytes(program[32..40].try_into().unwrap());
        if data_size == 0 || data_size > 4096 {
            return Err(invalid("invalid PT_INTERP size"));
        }
        let mut bytes = vec![0_u8; data_size as usize];
        file.seek(SeekFrom::Start(data_offset))?;
        file.read_exact(&mut bytes)?;
        let end = bytes
            .iter()
            .position(|byte| *byte == 0)
            .unwrap_or(bytes.len());
        interpreter = Some(String::from_utf8_lossy(&bytes[..end]).into_owned());
        break;
    }
    Ok(ElfInfo {
        machine,
        kind,
        interp: interpreter,
    })
}

fn expect_machine(machine: u16, role: &str) -> io::Result<()> {
    let expected = if cfg!(target_arch = "aarch64") {
        183
    } else if cfg!(target_arch = "x86_64") {
        62
    } else {
        return Err(invalid("unsupported BNL host architecture"));
    };
    if machine != expected {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            format!("{role} has ELF machine {machine}, expected {expected}"),
        ));
    }
    Ok(())
}

fn invalid(message: &str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, message.to_owned())
}

fn unix_ms() -> u128 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_millis())
        .unwrap_or_default()
}

fn read_tail(path: &Path) -> String {
    let Ok(mut file) = File::open(path) else {
        return String::new();
    };
    let length = file.metadata().map(|metadata| metadata.len()).unwrap_or(0);
    if length > TAIL_BYTES {
        use std::io::{Seek, SeekFrom};
        let _ = file.seek(SeekFrom::Start(length - TAIL_BYTES));
    }
    let mut bytes = Vec::new();
    let _ = file.read_to_end(&mut bytes);
    String::from_utf8_lossy(&bytes).into_owned()
}

fn json_escape(value: &str) -> String {
    let mut escaped = String::with_capacity(value.len() + 8);
    for character in value.chars() {
        match character {
            '"' => escaped.push_str("\\\""),
            '\\' => escaped.push_str("\\\\"),
            '\n' => escaped.push_str("\\n"),
            '\r' => escaped.push_str("\\r"),
            '\t' => escaped.push_str("\\t"),
            character if character < ' ' => {
                use std::fmt::Write as _;
                let _ = write!(&mut escaped, "\\u{:04x}", character as u32);
            }
            character => escaped.push(character),
        }
    }
    escaped
}

fn write_report(report: &Report, path: &Path) -> io::Result<()> {
    let mut output = String::new();
    output.push_str("{\n");
    output.push_str(&format!("  \"ok\": {},\n", report.success()));
    output.push_str("  \"schemaVersion\": 1,\n");
    output.push_str(&format!("  \"mode\": \"{}\",\n", report.mode.name()));
    output.push_str(&format!(
        "  \"sessionId\": \"{}\",\n",
        json_escape(&report.session_id)
    ));
    output.push_str(&format!("  \"durationMs\": {},\n", report.duration_ms));
    output.push_str("  \"launch\": {\n");
    output.push_str(&format!(
        "    \"executable\": \"{}\",\n",
        json_escape(&report.executable.to_string_lossy())
    ));
    output.push_str(&format!(
        "    \"interpreter\": {},\n",
        report
            .interpreter
            .as_deref()
            .map(|value| format!("\"{}\"", json_escape(value)))
            .unwrap_or_else(|| "null".to_owned())
    ));
    output.push_str(&format!(
        "    \"libraryPath\": \"{}\",\n",
        json_escape(&if report.mode == Mode::Glibc {
            format!(
                "{}:{}",
                report.session.display(),
                report.native_dir.display()
            )
        } else {
            report.native_dir.to_string_lossy().into_owned()
        })
    ));
    output.push_str(&format!(
        "    \"argv\": [{}],\n",
        report
            .argv
            .iter()
            .map(|value| format!("\"{}\"", json_escape(value)))
            .collect::<Vec<_>>()
            .join(", ")
    ));
    output.push_str(&format!(
        "    \"cwd\": \"{}\",\n",
        json_escape(&report.session.to_string_lossy())
    ));
    output.push_str(&format!(
        "    \"pid\": {},\n",
        report
            .pid
            .map(|pid| pid.to_string())
            .unwrap_or_else(|| "null".to_owned())
    ));
    output.push_str(&format!(
        "    \"processGroup\": {}\n",
        report
            .pid
            .map(|pid| pid.to_string())
            .unwrap_or_else(|| "null".to_owned())
    ));
    output.push_str("  },\n");
    output.push_str("  \"stages\": [\n");
    for (index, stage) in report.stages.iter().enumerate() {
        output.push_str("    {");
        output.push_str(&format!("\"name\": \"{}\", ", json_escape(&stage.name)));
        output.push_str(&format!("\"status\": \"{}\", ", json_escape(&stage.status)));
        output.push_str(&format!("\"durationMs\": {}, ", stage.duration_ms));
        output.push_str(&format!(
            "\"errno\": {}, ",
            stage
                .errno
                .map(|value| value.to_string())
                .unwrap_or_else(|| "null".to_owned())
        ));
        output.push_str(&format!("\"detail\": \"{}\"}}", json_escape(&stage.detail)));
        if index + 1 != report.stages.len() {
            output.push(',');
        }
        output.push('\n');
    }
    output.push_str("  ],\n");
    output.push_str("  \"exit\": {");
    output.push_str(&format!(
        "\"code\": {}, ",
        report
            .status
            .and_then(|status| status.code())
            .map(|value| value.to_string())
            .unwrap_or_else(|| "null".to_owned())
    ));
    output.push_str(&format!(
        "\"signal\": {}, ",
        report
            .status
            .and_then(|status| status.signal())
            .map(|value| value.to_string())
            .unwrap_or_else(|| "null".to_owned())
    ));
    output.push_str(&format!("\"timedOut\": {}, ", report.timed_out));
    output.push_str(&format!("\"cancelled\": {}, ", report.cancelled));
    output.push_str(&format!("\"controlLost\": {}}},\n", report.control_lost));
    output.push_str(&format!(
        "  \"error\": {},\n",
        report
            .error
            .as_deref()
            .map(|value| format!("\"{}\"", json_escape(value)))
            .unwrap_or_else(|| "null".to_owned())
    ));
    output.push_str(&format!(
        "  \"stdoutTail\": \"{}\",\n",
        json_escape(&read_tail(&report.session.join("stdout.txt")))
    ));
    output.push_str(&format!(
        "  \"stderrTail\": \"{}\"\n",
        json_escape(&read_tail(&report.session.join("stderr.txt")))
    ));
    output.push_str("}\n");
    let temporary = path.with_extension("json.tmp");
    fs::write(&temporary, output)?;
    fs::rename(temporary, path)
}
