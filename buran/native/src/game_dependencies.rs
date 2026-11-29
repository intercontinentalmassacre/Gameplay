//! Resolve the installers and registry values a game needs before it starts.
//!
//! Buran builds the plan from Steam's declared install script paths and conventional
//! game-local scripts and redistributable folders.

use std::collections::HashSet;
use std::fs::{self, File};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};

const MAX_SCRIPT_BYTES: u64 = 1024 * 1024;
const MAX_SCRIPTS: usize = 64;
const MAX_VDF_DEPTH: usize = 64;
const MAX_VDF_NODES: usize = 20_000;
const MAX_SCAN_ENTRIES: usize = 20_000;
const MAX_SCAN_DEPTH: usize = 3;
const MAX_REDIST_FILES: usize = 512;
const MAX_STEPS: usize = 256;
const MAX_REGISTRY: usize = 128;
const MAX_ARGUMENTS: usize = 64;
const CLAIMED_OS_TYPE: &str = "10";
const GUEST_USER: &str = "buran";
const SHARED_INSTALL: &str = "C:/Program Files (x86)/Steam/steamapps/common/Steamworks Shared";
const SHARED_PREFIX: &str = "c:/program files (x86)/steam/steamapps/common/steamworks shared/";
const PSPC_INSTALLER: &str = "a:/sb/binaries/win64/install_pspc_sdk_runtime.bat";

/// One installer to run in the game prefix before the game itself.
#[derive(Debug, PartialEq, Eq)]
pub struct Step {
    pub executable: PathBuf,
    pub arguments: Vec<String>,
    /// Registry key that records a completed install, without the value name.
    pub marker: String,
    pub value: String,
    pub minimum: i64,
}

#[derive(Debug, PartialEq, Eq)]
pub struct Registry {
    pub key: String,
    pub name: String,
    /// `REG_SZ` or `REG_DWORD`.
    pub kind: String,
    pub value: String,
}

#[derive(Debug, Default, PartialEq, Eq)]
pub struct Plan {
    pub steps: Vec<Step>,
    pub registry: Vec<Registry>,
}

impl Plan {
    pub fn is_empty(&self) -> bool {
        self.steps.is_empty() && self.registry.is_empty()
    }
}

fn invalid(message: &str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidInput, message)
}

/// Build the dependency plan for an absolute game install directory.
pub fn resolve(
    game: &Path,
    language: &str,
    prefix_bits: u32,
    declared: &[String],
) -> io::Result<Plan> {
    if !game.is_absolute() {
        return Err(invalid("expected an absolute game directory"));
    }
    let game = fs::canonicalize(game)?;
    if !game.is_dir() {
        return Err(invalid("expected a game directory"));
    }
    let shared = game
        .parent()
        .map(|parent| parent.join("Steamworks Shared"))
        .and_then(|path| {
            let canonical = fs::canonicalize(&path).ok()?;
            (canonical == path && canonical.is_dir()).then_some(canonical)
        });

    let mut scripts = Vec::new();
    let mut seen = HashSet::new();
    for declaration in declared.iter().take(MAX_SCRIPTS) {
        let Some((scope, relative)) = declaration.split_once(':') else {
            continue;
        };
        if !safe_relative(relative) {
            continue;
        }
        let local = scoped_script(&game, relative);
        let script = match scope {
            "game" => local,
            "shared" => local.or_else(|| scoped_script(shared.as_deref()?, relative)),
            _ => None,
        };
        if let Some(script) = script.filter(|path| seen.insert(path.clone())) {
            scripts.push(script);
        }
    }
    let mut conventional = Vec::new();
    let mut budget = MAX_SCAN_ENTRIES;
    collect_scripts(&game, 0, &mut budget, &mut conventional)?;
    conventional.sort();
    scripts.extend(
        conventional
            .into_iter()
            .filter(|path| seen.insert(path.clone())),
    );
    scripts.truncate(MAX_SCRIPTS);

    let mut plan = Plan::default();
    let mut invocations = HashSet::new();
    let mut installed = HashSet::new();
    for script in scripts {
        collect_script(
            &script,
            &game,
            shared.as_deref(),
            language,
            prefix_bits,
            &mut plan,
            &mut invocations,
            &mut installed,
        );
    }
    redistributables(&game, &mut plan, &mut installed);
    plan.steps.truncate(MAX_STEPS);
    plan.registry.truncate(MAX_REGISTRY);
    Ok(plan)
}

fn scoped_script(root: &Path, relative: &str) -> Option<PathBuf> {
    let file = fs::canonicalize(find_file(root, relative)?).ok()?;
    (file.starts_with(root) && file.is_file()).then_some(file)
}

/// Write the plan as tab-separated records: `S` for a step, `R` for a registry value.
pub fn write(plan: &Plan, mut out: impl Write) -> io::Result<()> {
    for step in &plan.steps {
        write!(
            out,
            "S\t{}\t{}\t{}\t{}\t{}",
            step.executable.display(),
            step.marker,
            step.value,
            step.minimum,
            step.arguments.len()
        )?;
        for argument in &step.arguments {
            write!(out, "\t{argument}")?;
        }
        out.write_all(b"\n")?;
    }
    for entry in &plan.registry {
        writeln!(
            out,
            "R\t{}\t{}\t{}\t{}",
            entry.key, entry.name, entry.kind, entry.value
        )?;
    }
    out.write_all(b"END\n")
}

fn collect_scripts(
    directory: &Path,
    depth: usize,
    budget: &mut usize,
    scripts: &mut Vec<PathBuf>,
) -> io::Result<()> {
    if depth > MAX_SCAN_DEPTH || *budget == 0 || scripts.len() >= MAX_SCRIPTS {
        return Ok(());
    }
    let Ok(entries) = fs::read_dir(directory) else {
        return Ok(());
    };
    for entry in entries {
        if *budget == 0 || scripts.len() >= MAX_SCRIPTS {
            return Ok(());
        }
        let Ok(entry) = entry else { continue };
        *budget -= 1;
        let Ok(file_type) = entry.file_type() else {
            continue;
        };
        if file_type.is_symlink() {
            continue;
        }
        let path = entry.path();
        if file_type.is_dir() {
            collect_scripts(&path, depth + 1, budget, scripts)?;
        } else if file_type.is_file()
            && entry
                .file_name()
                .to_string_lossy()
                .eq_ignore_ascii_case("installscript.vdf")
        {
            scripts.push(path);
        }
    }
    Ok(())
}

struct Node {
    name: String,
    value: String,
    block: bool,
    children: Vec<Node>,
}

fn parse_vdf(text: &str) -> Option<Vec<Node>> {
    let mut parser = VdfParser {
        bytes: text.as_bytes(),
        index: 0,
        nodes: 0,
    };
    parser.skip();
    if parser.bytes.get(parser.index) == Some(&b'{') {
        parser.index += 1;
        return parser.entries(1, true);
    }
    parser.entries(0, false)
}

struct VdfParser<'a> {
    bytes: &'a [u8],
    index: usize,
    nodes: usize,
}

enum Token {
    Value(String),
    Open,
    Close,
    End,
}

impl VdfParser<'_> {
    fn skip(&mut self) {
        loop {
            while self
                .bytes
                .get(self.index)
                .is_some_and(u8::is_ascii_whitespace)
            {
                self.index += 1;
            }
            match (self.bytes.get(self.index), self.bytes.get(self.index + 1)) {
                (Some(b'/'), Some(b'/')) => {
                    while self
                        .bytes
                        .get(self.index)
                        .is_some_and(|byte| *byte != b'\n')
                    {
                        self.index += 1;
                    }
                }
                (Some(b'/'), Some(b'*')) => {
                    self.index += 2;
                    while self.index + 1 < self.bytes.len()
                        && !(self.bytes[self.index] == b'*' && self.bytes[self.index + 1] == b'/')
                    {
                        self.index += 1;
                    }
                    self.index = (self.index + 2).min(self.bytes.len());
                }
                _ => return,
            }
        }
    }

    fn token(&mut self) -> Option<Token> {
        self.skip();
        let Some(byte) = self.bytes.get(self.index) else {
            return Some(Token::End);
        };
        match *byte {
            b'{' => {
                self.index += 1;
                Some(Token::Open)
            }
            b'}' => {
                self.index += 1;
                Some(Token::Close)
            }
            b'"' => self.quoted().map(Token::Value),
            _ => self
                .raw()
                .filter(|value| !value.is_empty())
                .map(Token::Value),
        }
    }

    fn raw(&mut self) -> Option<String> {
        let start = self.index;
        while let Some(byte) = self.bytes.get(self.index) {
            if byte.is_ascii_whitespace() || matches!(byte, b'{' | b'}' | b'"') {
                break;
            }
            self.index += 1;
        }
        Some(String::from_utf8(self.bytes.get(start..self.index)?.to_vec()).ok()?)
    }

    fn quoted(&mut self) -> Option<String> {
        self.index += 1;
        let mut value = Vec::new();
        loop {
            let byte = *self.bytes.get(self.index)?;
            self.index += 1;
            match byte {
                b'"' => return String::from_utf8(value).ok(),
                b'\\' => {
                    let escaped = *self.bytes.get(self.index)?;
                    self.index += 1;
                    value.push(match escaped {
                        b'n' => b'\n',
                        b't' => b'\t',
                        b'r' => b'\r',
                        other => other,
                    });
                }
                other => value.push(other),
            }
        }
    }

    fn entries(&mut self, depth: usize, closing: bool) -> Option<Vec<Node>> {
        if depth > MAX_VDF_DEPTH {
            return None;
        }
        let mut nodes = Vec::new();
        loop {
            match self.token()? {
                Token::End => return if closing { None } else { Some(nodes) },
                Token::Close => return if closing { Some(nodes) } else { None },
                Token::Open => return None,
                Token::Value(name) => match self.token()? {
                    Token::Open => {
                        let children = self.entries(depth + 1, true)?;
                        self.count()?;
                        nodes.push(Node {
                            name,
                            value: String::new(),
                            block: true,
                            children,
                        });
                    }
                    Token::Value(value) => {
                        self.count()?;
                        nodes.push(Node {
                            name,
                            value,
                            block: false,
                            children: Vec::new(),
                        });
                    }
                    _ => return None,
                },
            }
        }
    }

    fn count(&mut self) -> Option<()> {
        self.nodes += 1;
        (self.nodes <= MAX_VDF_NODES).then_some(())
    }
}

fn collect_script(
    script: &Path,
    game: &Path,
    shared: Option<&Path>,
    language: &str,
    bits: u32,
    plan: &mut Plan,
    invocations: &mut HashSet<(PathBuf, Vec<String>, String, String, i64)>,
    installed: &mut HashSet<PathBuf>,
) {
    let Ok(metadata) = fs::metadata(script) else {
        return;
    };
    if !metadata.is_file() || metadata.len() > MAX_SCRIPT_BYTES {
        return;
    }
    let Ok(file) = File::open(script) else {
        return;
    };
    let mut bytes = Vec::new();
    if file.take(MAX_SCRIPT_BYTES).read_to_end(&mut bytes).is_err() {
        return;
    }
    let Some(nodes) = parse_vdf(&String::from_utf8_lossy(&bytes)) else {
        return;
    };
    // A script that ships in Steamworks Shared installs from there, not from the game.
    let install = if shared.is_some_and(|directory| script.starts_with(directory)) {
        SHARED_INSTALL
    } else {
        "A:"
    };
    let variables = environment(install);
    let is64 = bits == 64;
    for action in run_actions(&nodes, &variables) {
        if action.windows64.is_some_and(|value| value != is64) {
            continue;
        }
        if action
            .os_type
            .as_deref()
            .is_some_and(|value| {
                let value = value.trim();
                value != CLAIMED_OS_TYPE && !value.eq_ignore_ascii_case("Windows 10")
            })
        {
            continue;
        }
        let Some((root, relative)) = source_path(&action.process, game, shared) else {
            continue;
        };
        if !safe_relative(&relative) {
            continue;
        }
        if is_uninstaller(&action.name) || is_uninstaller(relative.rsplit('/').next().unwrap_or(""))
        {
            continue;
        }
        let arguments = split_command(&action.command);
        if arguments.len() > MAX_ARGUMENTS
            || arguments.iter().any(|argument| {
                is_uninstall_argument(argument)
                    || argument.contains("://")
                    || argument.chars().any(char::is_control)
            })
        {
            continue;
        }
        let Some(executable) = find_file(root, &relative) else {
            continue;
        };
        let (Ok(executable), Ok(root)) = (fs::canonicalize(&executable), fs::canonicalize(root))
        else {
            continue;
        };
        if !executable.starts_with(&root) {
            continue;
        }
        let extension = executable
            .extension()
            .and_then(|value| value.to_str())
            .unwrap_or("")
            .to_ascii_lowercase();
        let installer = match extension.as_str() {
            "exe" | "msi" => true,
            // The SDK installer must run beside its MSI files, so the script drives it.
            "bat" => is_pspc(&action),
            _ => false,
        };
        if !installer {
            continue;
        }
        let (marker, value) = marker(&action, script, game, shared);
        let minimum = action.minimum.max(1);
        if !invocations.insert((executable.clone(), arguments.clone(), marker.to_lowercase(), value.to_lowercase(), minimum)) {
            continue;
        }
        installed.insert(executable.clone());
        plan.steps.push(Step {
            executable,
            arguments,
            marker,
            value,
            minimum,
        });
    }
    for entry in registry_actions(&nodes, language, &variables) {
        let duplicate = plan.registry.iter().any(|existing| {
            existing.key.eq_ignore_ascii_case(&entry.key)
                && existing.name.eq_ignore_ascii_case(&entry.name)
        });
        if !duplicate {
            plan.registry.push(entry);
        }
    }
}

struct RunAction {
    name: String,
    process: String,
    command: String,
    has_run_key: Option<String>,
    minimum: i64,
    windows64: Option<bool>,
    os_type: Option<String>,
}

fn run_actions(nodes: &[Node], variables: &[(&'static str, String)]) -> Vec<RunAction> {
    let Some(section) = find_block(nodes, "Run Process") else {
        return Vec::new();
    };
    let mut actions = Vec::new();
    for entry in &section.children {
        let mut processes: Vec<(u32, String)> = Vec::new();
        let mut commands: Vec<(u32, String)> = Vec::new();
        let mut has_run_key = None;
        let mut minimum = 0i64;
        let mut windows64 = None;
        let mut os_type = None;
        for child in &entry.children {
            if let Some((is_process, number)) = run_process_field(&child.name) {
                let value = expand(&child.value, variables);
                if is_process {
                    processes.push((number, value));
                } else {
                    commands.push((number, value));
                }
                continue;
            }
            match child.name.to_ascii_lowercase().as_str() {
                "hasrunkey" => has_run_key = Some(expand(&child.value, variables)),
                "minimumhasrunvalue" => minimum = child.value.trim().parse().unwrap_or(0),
                "requirement_os" => {
                    for part in &child.children {
                        match part.name.to_ascii_lowercase().as_str() {
                            "is64bitwindows" => windows64 = Some(part.value.trim() == "1"),
                            "ostype" => os_type = Some(part.value.trim().to_string()),
                            _ => {}
                        }
                    }
                }
                _ => {}
            }
        }
        processes.sort_by_key(|(number, _)| *number);
        for (position, (number, process)) in processes.iter().enumerate() {
            if process.is_empty() {
                continue;
            }
            let name = if position == 0 {
                entry.name.clone()
            } else {
                format!("{} ({number})", entry.name)
            };
            actions.push(RunAction {
                name,
                process: process.clone(),
                command: commands
                    .iter()
                    .find(|(index, _)| index == number)
                    .map(|(_, value)| value.clone())
                    .unwrap_or_default(),
                has_run_key: has_run_key.clone(),
                minimum,
                windows64,
                os_type: os_type.clone(),
            });
        }
    }
    actions
}

fn run_process_field(name: &str) -> Option<(bool, u32)> {
    let name = name.trim();
    let head = name.get(..7)?;
    let (bit, is_process) = if head.eq_ignore_ascii_case("process") {
        (&name[7..], true)
    } else if head.eq_ignore_ascii_case("command") {
        (&name[7..], false)
    } else {
        return None;
    };
    let bit = bit.trim();
    if bit.is_empty() {
        return Some((is_process, 1));
    }
    if !bit.bytes().all(|byte| byte.is_ascii_digit()) {
        return None;
    }
    Some((is_process, bit.parse().ok()?))
}

fn registry_actions(
    nodes: &[Node],
    language: &str,
    variables: &[(&'static str, String)],
) -> Vec<Registry> {
    let Some(section) = find_block(nodes, "Registry") else {
        return Vec::new();
    };
    let mut entries = Vec::new();
    for key_node in &section.children {
        let expanded = expand(&key_node.name, variables);
        let Some(key) = hive_key(&expanded) else { continue };
        if !valid_registry_key(&key) {
            continue;
        }
        let mut strings: Vec<(String, String)> = Vec::new();
        let mut dwords: Vec<(String, i64)> = Vec::new();
        let mut overrides: Vec<(String, Vec<(String, String)>, Vec<(String, i64)>)> = Vec::new();
        for child in &key_node.children {
            match child.name.to_ascii_lowercase().as_str() {
                "string" => {
                    for entry in &child.children {
                        strings.push((entry.name.clone(), expand(&entry.value, variables)));
                    }
                }
                "dword" => {
                    for entry in &child.children {
                        dwords.push((entry.name.clone(), entry.value.trim().parse().unwrap_or(0)));
                    }
                }
                name => overrides.push((
                    name.to_string(),
                    registry_values(child, "string", variables),
                    registry_dwords(child),
                )),
            }
        }
        if let Some((_, language_strings, language_dwords)) = overrides
            .iter()
            .find(|(name, _, _)| name.eq_ignore_ascii_case(language))
        {
            for (name, value) in language_strings {
                match strings
                    .iter_mut()
                    .find(|(existing, _)| existing.eq_ignore_ascii_case(name))
                {
                    Some(slot) => slot.1 = value.clone(),
                    None => strings.push((name.clone(), value.clone())),
                }
            }
            for (name, value) in language_dwords {
                match dwords
                    .iter_mut()
                    .find(|(existing, _)| existing.eq_ignore_ascii_case(name))
                {
                    Some(slot) => slot.1 = *value,
                    None => dwords.push((name.clone(), *value)),
                }
            }
        }
        for (name, value) in strings {
            push_registry(&mut entries, &key, name, "REG_SZ", value);
        }
        for (name, value) in dwords {
            push_registry(&mut entries, &key, name, "REG_DWORD", value.to_string());
        }
    }
    entries
}

fn registry_values(
    node: &Node,
    section: &str,
    variables: &[(&'static str, String)],
) -> Vec<(String, String)> {
    node.children
        .iter()
        .filter(|child| child.name.eq_ignore_ascii_case(section))
        .flat_map(|child| {
            child
                .children
                .iter()
                .map(|entry| (entry.name.clone(), expand(&entry.value, variables)))
        })
        .collect()
}

fn registry_dwords(node: &Node) -> Vec<(String, i64)> {
    node.children
        .iter()
        .filter(|child| child.name.eq_ignore_ascii_case("dword"))
        .flat_map(|child| {
            child
                .children
                .iter()
                .map(|entry| (entry.name.clone(), entry.value.trim().parse().unwrap_or(0)))
        })
        .collect()
}

fn push_registry(entries: &mut Vec<Registry>, key: &str, name: String, kind: &str, value: String) {
    if name.is_empty() || name.chars().any(char::is_control) || value.chars().any(char::is_control)
    {
        return;
    }
    entries.push(Registry {
        key: key.to_string(),
        name,
        kind: kind.to_string(),
        value,
    });
}

fn find_block<'a>(nodes: &'a [Node], name: &str) -> Option<&'a Node> {
    if let Some(node) = nodes
        .iter()
        .find(|node| node.block && node.name.eq_ignore_ascii_case(name))
    {
        return Some(node);
    }
    // Steam wraps the sections in one `"InstallScript"` block; older scripts do not.
    nodes.iter().filter(|node| node.block).find_map(|node| {
        node.children
            .iter()
            .find(|child| child.block && child.name.eq_ignore_ascii_case(name))
    })
}

fn environment(install: &str) -> Vec<(&'static str, String)> {
    vec![
        ("INSTALLDIR", install.to_string()),
        ("ROOTDRIVE", "C:".to_string()),
        (
            "APPDATA",
            format!("C:\\users\\{GUEST_USER}\\AppData\\Roaming"),
        ),
        (
            "LOCALAPPDATA",
            format!("C:\\users\\{GUEST_USER}\\AppData\\Local"),
        ),
        ("USER_MYDOCS", format!("C:\\users\\{GUEST_USER}\\Documents")),
        ("COMMON_MYDOCS", "C:\\users\\Public\\Documents".to_string()),
        ("WinDir", "C:\\windows".to_string()),
        ("STEAMPATH", "C:\\Program Files (x86)\\Steam".to_string()),
    ]
}

fn expand(value: &str, variables: &[(&'static str, String)]) -> String {
    let mut result = String::with_capacity(value.len());
    let mut rest = value;
    while let Some(start) = rest.find('%') {
        result.push_str(&rest[..start]);
        let after = &rest[start + 1..];
        let Some(end) = after.find('%') else {
            result.push_str(&rest[start..]);
            return result;
        };
        let name = &after[..end];
        match variables
            .iter()
            .find(|(key, _)| key.eq_ignore_ascii_case(name))
        {
            Some((_, replacement)) => result.push_str(replacement),
            None => {
                result.push('%');
                result.push_str(name);
                result.push('%');
            }
        }
        rest = &after[end + 1..];
    }
    result.push_str(rest);
    result
}

/// Resolve the script's process to the host root it lives under and its relative path.
fn source_path<'a>(
    process: &str,
    game: &'a Path,
    shared: Option<&'a Path>,
) -> Option<(&'a Path, String)> {
    let process = process.trim().trim_matches('"').replace('\\', "/");
    let lower = process.to_ascii_lowercase();
    if lower.starts_with("a:/") {
        return Some((game, process[3..].to_string()));
    }
    if lower.starts_with(SHARED_PREFIX) {
        return Some((shared?, process[SHARED_PREFIX.len()..].to_string()));
    }
    if !process.contains(':') && !process.starts_with('/') {
        return Some((
            game,
            process.strip_prefix("./").unwrap_or(&process).to_string(),
        ));
    }
    None
}

fn safe_relative(path: &str) -> bool {
    !path.is_empty()
        && !path.contains(':')
        && !path.contains('\\')
        && path.split('/').all(|part| {
            !part.is_empty() && part != "." && part != ".." && !part.chars().any(char::is_control)
        })
}

fn is_uninstaller(name: &str) -> bool {
    let name = name.to_ascii_lowercase();
    if name.contains("uninstall") {
        return true;
    }
    let Some(rest) = name.strip_prefix("unins") else {
        return false;
    };
    rest.as_bytes().first().is_some_and(u8::is_ascii_digit)
}

fn is_uninstall_argument(argument: &str) -> bool {
    if !argument.starts_with('/') && !argument.starts_with('-') {
        return false;
    }
    let option = argument
        .trim_start_matches(['/', '-'])
        .split('=')
        .next()
        .unwrap_or("")
        .to_ascii_lowercase();
    matches!(
        option.as_str(),
        "u" | "x" | "uninstall" | "remove" | "revoke"
    ) || option.starts_with("x{")
}

fn is_pspc(action: &RunAction) -> bool {
    action
        .process
        .trim()
        .trim_matches('"')
        .replace('\\', "/")
        .eq_ignore_ascii_case(PSPC_INSTALLER)
        && action.command.trim().eq_ignore_ascii_case("quiet")
}

/// Find `relative` under `root`, matching each segment without regard to case.
fn find_file(root: &Path, relative: &str) -> Option<PathBuf> {
    let mut path = root.to_path_buf();
    for part in relative.split('/').filter(|part| !part.is_empty()) {
        let direct = path.join(part);
        if direct.exists() {
            path = direct;
            continue;
        }
        let entry = fs::read_dir(&path)
            .ok()?
            .filter_map(Result::ok)
            .find(|entry| {
                entry
                    .file_name()
                    .to_string_lossy()
                    .eq_ignore_ascii_case(part)
            })?;
        path = entry.path();
    }
    Some(path)
}

/// Command-line splitting with quoted arguments and `\\`/`\"` escapes.
fn split_command(command: &str) -> Vec<String> {
    let characters: Vec<char> = command.chars().collect();
    let mut arguments = Vec::new();
    let mut value = String::new();
    let mut quote = '\0';
    let mut has_argument = false;
    let mut index = 0;
    while index < characters.len() {
        let mut character = characters[index];
        if quote == '"' && character == '\\' {
            let start = index;
            while index + 1 < characters.len() && characters[index + 1] == '\\' {
                index += 1;
            }
            let run = index - start + 1;
            if index + 1 < characters.len() && characters[index + 1] == '"' {
                for _ in 0..run / 2 {
                    value.push('\\');
                }
                if run % 2 == 1 {
                    value.push('"');
                } else {
                    quote = '\0';
                }
                index += 1;
            } else {
                for backslash in &characters[start..=index] {
                    value.push(*backslash);
                }
            }
            index += 1;
            continue;
        }
        if quote != '\0' && character == quote {
            quote = '\0';
        } else if quote == '\0' && (character == '"' || (character == '\'' && !has_argument)) {
            quote = character;
            has_argument = true;
        } else if quote == '\0' && character == ' ' {
            if has_argument {
                arguments.push(std::mem::take(&mut value));
                has_argument = false;
            }
        } else {
            if quote == '\0'
                && character == '\\'
                && index + 1 < characters.len()
                && characters[index + 1] == ' '
            {
                index += 1;
                character = characters[index];
            }
            value.push(character);
            has_argument = true;
        }
        index += 1;
    }
    if has_argument {
        arguments.push(value);
    }
    arguments
}

fn marker(action: &RunAction, script: &Path, game: &Path, shared: Option<&Path>) -> (String, String) {
    if let Some(key) = action
        .has_run_key
        .as_deref()
        .filter(|key| valid_marker(key, &action.name))
    {
        let hive = if is_hkcu(key) { "HKCU" } else { "HKLM" };
        return (
            format!(
                "{hive}\\{}",
                strip_hive(key).trim_end_matches('\\')
            ),
            action.name.clone(),
        );
    }
    let (scope, relative) = if let Some(relative) = shared.and_then(|root| script.strip_prefix(root).ok()) {
        ("shared", relative)
    } else {
        ("game", script.strip_prefix(game).unwrap_or(script))
    };
    let identity = format!("{scope}\0{}\0{}", relative.display(), action.name);
    (
        format!(
            "HKLM\\Software\\Buran\\InstallScript\\{:08x}",
            fnv1a(identity.as_bytes())
        ),
        "Complete".to_string(),
    )
}

fn valid_marker(key: &str, name: &str) -> bool {
    key.contains('\\')
        && !key.chars().any(char::is_control)
        && !name.is_empty()
        && !name.contains('\\')
        && !name.chars().any(char::is_control)
        && (is_hkcu(key) || is_hklm(key))
}

fn valid_registry_key(key: &str) -> bool {
    (is_hkcu(key) || is_hklm(key)) && !key.chars().any(char::is_control)
}

fn is_hkcu(key: &str) -> bool {
    let key = key.to_ascii_lowercase();
    key.starts_with("hkcu\\") || key.starts_with("hkey_current_user\\")
}

fn is_hklm(key: &str) -> bool {
    let key = key.to_ascii_lowercase();
    key.starts_with("hklm\\") || key.starts_with("hkey_local_machine\\")
}

fn hive_key(key: &str) -> Option<String> {
    let original = key.split('\\').next()?.to_ascii_uppercase();
    if !is_hkcu(key) && !is_hklm(key) && (original.starts_with("HKEY_") ||
        matches!(original.as_str(), "HKCR" | "HKU" | "HKCC" | "HKPD" | "HKDD")) {
        return None;
    }
    let hive = if is_hkcu(key) { "HKCU" } else { "HKLM" };
    Some(format!("{hive}\\{}", strip_hive(key)))
}

fn strip_hive(key: &str) -> &str {
    for prefix in [
        "HKEY_LOCAL_MACHINE\\",
        "HKEY_CURRENT_USER\\",
        "HKLM\\",
        "HKCU\\",
    ] {
        if key
            .get(..prefix.len())
            .is_some_and(|head| head.eq_ignore_ascii_case(prefix))
        {
            return &key[prefix.len()..];
        }
    }
    key
}

fn fnv1a(bytes: &[u8]) -> u32 {
    let mut hash = 0x811c_9dc5u32;
    for byte in bytes {
        hash ^= u32::from(*byte);
        hash = hash.wrapping_mul(0x0100_0193);
    }
    hash
}

fn redistributables(game: &Path, plan: &mut Plan, installed: &mut HashSet<PathBuf>) {
    for (relative, arguments) in VCREDIST {
        if let Some(step) = redist_step(game, relative, arguments, "vcredist", installed) {
            plan.steps.push(step);
        }
    }
    scan_redist(
        game,
        &["_CommonRedist/PhysX", "redist", "Redist"],
        "physx",
        installed,
        |name| {
            (name.starts_with("physx") && (name.ends_with(".msi") || name.ends_with(".exe")))
                .then(|| vec!["/quiet".to_string(), "/norestart".to_string()])
        },
        plan,
    );
    scan_redist(
        game,
        &["_CommonRedist/OpenAL", "redist", "Redist"],
        "openal",
        installed,
        |name| {
            ((name == "oalinst.exe" || name.starts_with("openal")) && name.ends_with(".exe"))
                .then(|| vec!["/s".to_string()])
        },
        plan,
    );
    scan_redist(
        game,
        &[
            "_CommonRedist/xnafx",
            "_CommonRedist/XNA_40",
            "_CommonRedist/XNA",
            "redist",
            "Redist",
        ],
        "xna",
        installed,
        |name| {
            (name.starts_with("xna") && name.ends_with(".msi"))
                .then(|| vec!["/quiet".to_string(), "/norestart".to_string()])
        },
        plan,
    );
    // shortcut: Ubisoft Connect is only picked up from its conventional folder, so an
    // installer left in the game root is missed; upgrade if such installs need support.
    scan_redist(
        game,
        &["_CommonRedist/UbisoftConnect"],
        "ubisoftconnect",
        installed,
        |name| {
            matches!(name, "ubisoftconnectinstaller.exe" | "uplayinstaller.exe")
                .then(|| vec!["/S".to_string()])
        },
        plan,
    );
}

fn redist_step(
    game: &Path,
    relative: &str,
    arguments: &[&str],
    family: &str,
    installed: &mut HashSet<PathBuf>,
) -> Option<Step> {
    let executable = fs::canonicalize(find_file(game, relative)?).ok()?;
    if !executable.is_file()
        || !executable.starts_with(game)
        || !installed.insert(executable.clone())
    {
        return None;
    }
    Some(Step {
        value: redist_value(game, &executable, family),
        executable,
        arguments: arguments.iter().map(|value| value.to_string()).collect(),
        marker: "HKLM\\Software\\Buran\\Redist".to_string(),
        minimum: 1,
    })
}

fn redist_value(game: &Path, executable: &Path, family: &str) -> String {
    // The path includes both the release directory and the installer filename/architecture.
    let relative = executable.strip_prefix(game).unwrap_or(executable);
    format!("{family}-{:08x}", fnv1a(relative.as_os_str().as_encoded_bytes()))
}

fn scan_redist(
    game: &Path,
    roots: &[&str],
    family: &str,
    installed: &mut HashSet<PathBuf>,
    matcher: fn(&str) -> Option<Vec<String>>,
    plan: &mut Plan,
) {
    for root in roots {
        let directory = game.join(root);
        if !directory.is_dir() {
            continue;
        }
        let mut files = Vec::new();
        let mut budget = MAX_SCAN_ENTRIES;
        if collect_files(&directory, MAX_SCAN_DEPTH, &mut files, &mut budget, matcher).is_err() {
            continue;
        }
        files.sort();
        for file in files {
            let name = file
                .file_name()
                .and_then(|value| value.to_str())
                .unwrap_or("")
                .to_ascii_lowercase();
            let Some(arguments) = matcher(&name) else {
                continue;
            };
            let Ok(executable) = fs::canonicalize(&file) else {
                continue;
            };
            if !executable.is_file()
                || !executable.starts_with(game)
                || !installed.insert(executable.clone())
            {
                continue;
            }
            plan.steps.push(Step {
                value: redist_value(game, &executable, family),
                executable,
                arguments,
                marker: "HKLM\\Software\\Buran\\Redist".to_string(),
                minimum: 1,
            });
        }
    }
}

fn collect_files(directory: &Path, depth: usize, files: &mut Vec<PathBuf>, budget: &mut usize,
    matcher: fn(&str) -> Option<Vec<String>>) -> io::Result<()> {
    if depth == 0 || files.len() >= MAX_REDIST_FILES {
        return Ok(());
    }
    for entry in fs::read_dir(directory)? {
        if files.len() >= MAX_REDIST_FILES || *budget == 0 {
            return Ok(());
        }
        *budget -= 1;
        let Ok(entry) = entry else { continue };
        let Ok(file_type) = entry.file_type() else {
            continue;
        };
        if file_type.is_symlink() {
            continue;
        }
        if file_type.is_dir() {
            collect_files(&entry.path(), depth - 1, files, budget, matcher)?;
        } else if file_type.is_file() && matcher(&entry.file_name().to_string_lossy().to_ascii_lowercase()).is_some() {
            files.push(entry.path());
        }
    }
    Ok(())
}

/// Conventional redistributable locations, as the Winlator runtime knew them.
const VCREDIST: &[(&str, &[&str])] = &[
    ("_CommonRedist/vcredist/2005/vcredist_x86.exe", &["/Q"]),
    ("_CommonRedist/vcredist/2005/vcredist_x64.exe", &["/Q"]),
    ("_CommonRedist/vcredist/2008/vcredist_x86.exe", &["/qb!"]),
    ("_CommonRedist/vcredist/2008/vcredist_x64.exe", &["/qb!"]),
    (
        "_CommonRedist/vcredist/2010/vcredist_x86.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2010/vcredist_x64.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2012/vcredist_x86.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2012/vcredist_x64.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2013/vcredist_x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2013/vcredist_x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2015/vc_redist.x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2015/vc_redist.x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2017/vc_redist.x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2017/vc_redist.x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2019/vc_redist.x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/vcredist/2019/vc_redist.x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/VC_redist.x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/VC_redist.x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    ("_CommonRedist/MSVC2005/vcredist_x86.exe", &["/Q"]),
    ("_CommonRedist/MSVC2005_x64/vcredist_x64.exe", &["/Q"]),
    ("_CommonRedist/MSVC2008/vcredist_x86.exe", &["/qb!"]),
    ("_CommonRedist/MSVC2008_x64/vcredist_x64.exe", &["/qb!"]),
    (
        "_CommonRedist/MSVC2010/vcredist_x86.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2010_x64/vcredist_x64.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2012/vcredist_x86.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2012_x64/vcredist_x64.exe",
        &["/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2013/vcredist_x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2013_x64/vcredist_x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2015/VC_redist.x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2015_x64/VC_redist.x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2017/VC_redist.x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2017_x64/VC_redist.x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2019/VC_redist.x86.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    (
        "_CommonRedist/MSVC2019_x64/VC_redist.x64.exe",
        &["/install", "/quiet", "/norestart"],
    ),
    ("redist/vcredist_x86.exe", &["/Q"]),
    ("redist/vcredist_x64.exe", &["/Q"]),
];

#[cfg(test)]
mod tests {
    use super::*;

    fn scratch(name: &str) -> PathBuf {
        let root = std::env::temp_dir().join(format!("buran-deps-{name}-{}", std::process::id()));
        let _ = fs::remove_dir_all(&root);
        fs::create_dir_all(&root).unwrap();
        root
    }

    #[test]
    fn splits_quoted_arguments() {
        assert_eq!(
            split_command("/S /quiet=1 \"C:\\Program Files\\x.exe\" /D=%PATH%"),
            vec![
                "/S".to_string(),
                "/quiet=1".to_string(),
                "C:\\Program Files\\x.exe".to_string(),
                "/D=%PATH%".to_string()
            ]
        );
        assert_eq!(
            split_command("A:\\redist\\a.exe \"/x=1\""),
            vec!["A:\\redist\\a.exe".to_string(), "/x=1".to_string()]
        );
        assert!(split_command("   ").is_empty());
    }

    #[test]
    fn rejects_uninstallers_and_uninstall_switches() {
        assert!(is_uninstaller("Uninstall game"));
        assert!(is_uninstaller("unins000"));
        assert!(!is_uninstaller("VC_redist.x64.exe"));
        assert!(is_uninstall_argument("/x"));
        assert!(is_uninstall_argument("--uninstall"));
        assert!(!is_uninstall_argument("/quiet"));
    }

    #[test]
    fn finds_files_without_regard_to_case() {
        let root = scratch("case");
        fs::create_dir_all(root.join("_CommonRedist/MSVC2017")).unwrap();
        fs::write(root.join("_CommonRedist/MSVC2017/VC_redist.x86.exe"), b"1").unwrap();
        assert!(
            find_file(&root, "_CommonRedist/msvc2017/vc_redist.x86.exe")
                .unwrap()
                .is_file()
        );
        assert!(find_file(&root, "_CommonRedist/missing.exe").is_none());
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn parses_install_script_and_redistributables() {
        let root = scratch("plan");
        fs::create_dir_all(root.join("redist")).unwrap();
        fs::create_dir_all(root.join("_CommonRedist/MSVC2017")).unwrap();
        fs::write(root.join("redist/setup.exe"), b"1").unwrap();
        fs::write(root.join("redist/oalinst.exe"), b"1").unwrap();
        fs::write(root.join("_CommonRedist/MSVC2017/VC_redist.x86.exe"), b"1").unwrap();
        fs::write(
            root.join("installscript.vdf"),
            r#"
"InstallScript"
{
    "Registry"
    {
        "HKEY_LOCAL_MACHINE\\Software\\Game"
        {
            "string"
            {
                "InstallDir" "%INSTALLDIR%"
            }
            "dword"
            {
                "Version" "2"
            }
            "russian"
            {
                "string"
                {
                    "InstallDir" "A:\\Game"
                }
            }
        }
    }
    "Run Process"
    {
        "Redist"
        {
            "Process 1" "%INSTALLDIR%\\redist\\setup.exe"
            "Command 1" "/S /quiet"
            "HasRunKey" "HKEY_LOCAL_MACHINE\\Software\\Valve\\Steam\\Apps\\10\\Redist"
            "MinimumHasRunValue" "1"
        }
        "Uninstall"
        {
            "Process 1" "%INSTALLDIR%\\redist\\unins000.exe"
        }
    }
}
"#,
        )
        .unwrap();

        let plan = resolve(&root, "russian", 64, &[]).unwrap();
        let setup = plan
            .steps
            .iter()
            .find(|step| step.executable.ends_with("redist/setup.exe"))
            .unwrap();
        assert_eq!(
            setup.arguments,
            vec!["/S".to_string(), "/quiet".to_string()]
        );
        assert_eq!(
            setup.marker,
            "HKLM\\Software\\Valve\\Steam\\Apps\\10\\Redist"
        );
        assert_eq!(setup.value, "Redist");
        assert!(
            plan.steps
                .iter()
                .all(|step| !step.value.contains("Uninstall"))
        );
        // The conventional scan adds the redistributables that no script mentions.
        assert!(plan.steps.iter().any(|step| step.value.starts_with("openal-")));
        assert!(plan.steps.iter().any(|step| step.value.starts_with("vcredist-")));
        assert_eq!(plan.registry.len(), 2);
        let install = plan
            .registry
            .iter()
            .find(|entry| entry.name == "InstallDir")
            .unwrap();
        assert_eq!(install.value, "A:\\Game");
        assert_eq!(install.kind, "REG_SZ");
        let version = plan
            .registry
            .iter()
            .find(|entry| entry.name == "Version")
            .unwrap();
        assert_eq!(
            (version.kind.as_str(), version.value.as_str()),
            ("REG_DWORD", "2")
        );
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn skips_installers_outside_the_install() {
        let root = scratch("outside");
        fs::write(root.join("setup.exe"), b"1").unwrap();
        fs::write(
            root.join("installscript.vdf"),
            r#"
"InstallScript"
{
    "Run Process"
    {
        "Outside"
        {
            "Process 1" "C:\\Windows\\setup.exe"
        }
        "Traversal"
        {
            "Process 1" "A:/../setup.exe"
        }
        "Remote"
        {
            "Process 1" "A:\\setup.exe"
            "Command 1" "https://example.test/setup"
        }
        "Local"
        {
            "Process 1" "A:\\setup.exe"
            "Command 1" "/quiet"
            "Requirement_OS" { "OSType" "Windows 10" }
        }
    }
}
"#,
        )
        .unwrap();
        let plan = resolve(&root, "english", 64, &[]).unwrap();
        assert_eq!(plan.steps.len(), 1, "{:?}", plan.steps);
        assert_eq!(plan.steps[0].arguments, ["/quiet"]);
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn preserves_distinct_invocations_and_script_locations() {
        let root = scratch("invocations");
        fs::write(root.join("setup.exe"), b"1").unwrap();
        let script = r#""InstallScript" { "Run Process" {
            "Feature A" { "Process 1" "A:/setup.exe" "Command 1" "FEATURE=A" }
            "Feature A" { "Process 1" "A:/setup.exe" "Command 1" "FEATURE=A" }
            "Feature B" { "Process 1" "A:/setup.exe" "Command 1" "FEATURE=B" }
        } }"#;
        for path in ["a", "b"] {
            fs::create_dir(root.join(path)).unwrap();
            fs::write(root.join(path).join("installscript.vdf"), script).unwrap();
        }
        let plan = resolve(&root, "english", 64, &[]).unwrap();
        assert_eq!(plan.steps.len(), 4);
        assert_eq!(plan.steps.iter().map(|step| &step.marker).collect::<HashSet<_>>().len(), 4);
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn preserves_bare_registry_keys_and_rejects_unsupported_hives() {
        assert_eq!(hive_key("Software\\Test").as_deref(), Some("HKLM\\Software\\Test"));
        assert_eq!(hive_key("hkey_current_user\\Software\\Test").as_deref(), Some("HKCU\\Software\\Test"));
        assert_eq!(hive_key("HKCR\\Test"), None);
        assert_eq!(hive_key("HKEY_USERS\\Test"), None);
    }

    #[test]
    fn unrelated_files_do_not_fill_the_installer_budget() {
        let root = scratch("redist-budget");
        let dir = root.join("redist");
        fs::create_dir(&dir).unwrap();
        for index in 0..MAX_REDIST_FILES + 1 {
            fs::write(dir.join(format!("unrelated-{index}.txt")), []).unwrap();
        }
        fs::write(dir.join("oalinst.exe"), b"1").unwrap();
        let plan = resolve(&root, "english", 64, &[]).unwrap();
        assert_eq!(plan.steps.len(), 1);
        assert!(plan.steps[0].executable.ends_with("redist/oalinst.exe"));
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn resolves_installers_from_steamworks_shared() {
        let parent = scratch("shared");
        let game = parent.join("Game");
        let shared = parent.join("Steamworks Shared");
        fs::create_dir_all(&game).unwrap();
        fs::create_dir_all(shared.join("_CommonRedist/vcredist/2015")).unwrap();
        fs::write(
            shared.join("_CommonRedist/vcredist/2015/vc_redist.x64.exe"),
            b"1",
        )
        .unwrap();
        fs::write(
            shared.join("_CommonRedist/vcredist/2015/required.vdf"),
            r#"
"InstallScript"
{
    "Run Process"
    {
        "VC 2015"
        {
            "Process 1" "%INSTALLDIR%\\_CommonRedist\\vcredist\\2015\\vc_redist.x64.exe"
            "Command 1" "/install /quiet /norestart"
        }
    }
}
"#,
        )
        .unwrap();
        fs::copy(
            shared.join("_CommonRedist/vcredist/2015/required.vdf"),
            shared.join("installscript.vdf"),
        )
        .unwrap();
        assert!(resolve(&game, "english", 64, &[]).unwrap().is_empty());
        let wrong_scope = ["game:_CommonRedist/vcredist/2015/required.vdf".to_owned()];
        assert!(
            resolve(&game, "english", 64, &wrong_scope)
                .unwrap()
                .is_empty()
        );
        let declared = ["shared:_CommonRedist/vcredist/2015/required.vdf".to_owned()];
        let plan = resolve(&game, "english", 64, &declared).unwrap();
        let shared = fs::canonicalize(&shared).unwrap();
        assert!(
            plan.steps
                .iter()
                .any(|step| step.executable.starts_with(&shared)),
            "{:?}",
            plan.steps
        );
        let _ = fs::remove_dir_all(&parent);
    }

    #[test]
    fn resolves_a_deep_manifest_script_and_rejects_parent_paths() {
        let parent = scratch("manifest");
        let game = parent.join("Game");
        let relative = "vendor/setup/resources/steam/windows.vdf";
        let file = game.join(relative);
        fs::create_dir_all(file.parent().unwrap()).unwrap();
        let script = r#""InstallScript" { "Registry" { "HKLM\\Software\\Vendor" { "string" { "Product" "Game" } } } }"#;
        fs::write(file, script).unwrap();
        fs::write(parent.join("outside.vdf"), script).unwrap();
        let invalid = ["game:../outside.vdf".to_owned()];
        assert!(resolve(&game, "english", 64, &invalid).unwrap().is_empty());
        #[cfg(unix)]
        {
            std::os::unix::fs::symlink(parent.join("outside.vdf"), game.join("escaped.vdf"))
                .unwrap();
            let escaped = ["game:escaped.vdf".to_owned()];
            assert!(resolve(&game, "english", 64, &escaped).unwrap().is_empty());
        }
        let declared = [format!("game:{relative}")];
        let plan = resolve(&game, "english", 64, &declared).unwrap();
        assert_eq!(plan.registry.len(), 1);
        assert_eq!(plan.registry[0].name, "Product");
        let _ = fs::remove_dir_all(&parent);
    }

    #[test]
    fn skips_scripts_that_do_not_parse() {
        let root = scratch("malformed");
        fs::write(
            root.join("installscript.vdf"),
            b"\"InstallScript\" { \"Registry\" ",
        )
        .unwrap();
        let plan = resolve(&root, "english", 64, &[]).unwrap();
        assert!(plan.is_empty());
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn writes_step_records() {
        let plan = Plan {
            steps: vec![Step {
                executable: PathBuf::from("/games/x/redist/setup.exe"),
                arguments: vec!["/S".to_string()],
                marker: "HKLM\\Software\\X".to_string(),
                value: "Setup".to_string(),
                minimum: 1,
            }],
            registry: vec![Registry {
                key: "HKLM\\Software\\X".to_string(),
                name: "Value".to_string(),
                kind: "REG_SZ".to_string(),
                value: "1".to_string(),
            }],
        };
        let mut output = Vec::new();
        write(&plan, &mut output).unwrap();
        assert_eq!(
            String::from_utf8(output).unwrap(),
            "S\t/games/x/redist/setup.exe\tHKLM\\Software\\X\tSetup\t1\t1\t/S\nR\tHKLM\\Software\\X\tValue\tREG_SZ\t1\nEND\n"
        );
    }
}
