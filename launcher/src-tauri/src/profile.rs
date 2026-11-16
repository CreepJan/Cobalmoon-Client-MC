//! What lives inside a profile's game folder: mods (enable/disable, updates, compatibility), resource packs and
//! mod configuration files.
//!
//! Safety rules, on top of those in `mods.rs`:
//! - Installations used in place (`managed == false`) are read-only here: their folder is never written to.
//! - Nothing is deleted outright: removed mods and packs go to a per-profile trash and can be restored.
//! - Every change to a configuration file (or `options.txt`) first stores a timestamped backup that can be
//!   restored; files are written to a temporary file and renamed, so a crash never leaves half a file.

use crate::error::{Error, Result};
use crate::modrinth::{safe_file_name, safe_relative, Modrinth, Version};
use crate::store::{Instance, Paths};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};

const MAX_CONFIG_BYTES: u64 = 1024 * 1024;
const MAX_CONFIG_FILES: usize = 600;
const MAX_BACKUPS_PER_FILE: usize = 20;
pub const CONFIG_EXTENSIONS: &[&str] = &["json", "json5", "toml", "properties", "cfg", "conf", "ini", "txt", "yml", "yaml"];

fn now_ms() -> u128 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0)
}

/// Writes go only to folders Cobalmoon owns.
pub fn require_managed(inst: &Instance) -> Result<()> {
    if inst.managed {
        Ok(())
    } else {
        Err(Error::msg("Esta instalación se usa en su sitio: Cobalmoon no modifica sus archivos. Impórtala como copia para gestionarlos desde aquí."))
    }
}

/// Atomic write: temporary file next to the target, then rename.
fn write_atomic(path: &Path, bytes: &[u8]) -> Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let mut tmp = path.as_os_str().to_os_string();
    tmp.push(".cobalmoon-tmp");
    let tmp = PathBuf::from(tmp);
    std::fs::write(&tmp, bytes)?;
    std::fs::rename(&tmp, path).inspect_err(|_| {
        let _ = std::fs::remove_file(&tmp);
    })?;
    Ok(())
}

/// `file` must be directly inside `dir` (after resolving links), so paths from the UI cannot escape.
fn inside(dir: &Path, file: &Path) -> Result<PathBuf> {
    let file_c = file.canonicalize().map_err(|_| Error::msg("No se encuentra el archivo."))?;
    let dir_c = dir.canonicalize().map_err(|_| Error::msg("No se encuentra la carpeta."))?;
    if file_c.parent() != Some(dir_c.as_path()) {
        return Err(Error::msg("Ese archivo no pertenece a este perfil."));
    }
    Ok(file_c)
}

// ---- trash --------------------------------------------------------------------------------------

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct TrashEntry {
    pub id: String,
    pub name: String,
    /// "mod" or "resourcepack".
    pub kind: String,
    /// Folder it came from (restored there).
    pub original_dir: String,
    pub deleted_at: u64,
}

fn trash_dir(paths: &Paths, inst: &Instance) -> PathBuf {
    paths.root.join("trash").join(&inst.id)
}

fn trash_index(paths: &Paths, inst: &Instance) -> Vec<TrashEntry> {
    std::fs::read(trash_dir(paths, inst).join("index.json")).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default()
}

fn save_trash_index(paths: &Paths, inst: &Instance, list: &[TrashEntry]) -> Result<()> {
    write_atomic(&trash_dir(paths, inst).join("index.json"), &serde_json::to_vec_pretty(list)?)
}

/// Moves a file or folder to the profile's trash (instead of deleting it).
pub fn move_to_trash(paths: &Paths, inst: &Instance, path: &Path, kind: &str) -> Result<TrashEntry> {
    let name = path.file_name().map(|n| n.to_string_lossy().into_owned()).ok_or_else(|| Error::msg("archivo no válido"))?;
    let id = format!("{}-{}", now_ms(), name);
    let dir = trash_dir(paths, inst);
    std::fs::create_dir_all(&dir)?;
    std::fs::rename(path, dir.join(&id)).or_else(|_| {
        // Different drive: copy then remove.
        if path.is_dir() {
            crate::mods::copy_dir(path, &dir.join(&id))?;
            std::fs::remove_dir_all(path)?;
        } else {
            std::fs::copy(path, dir.join(&id))?;
            std::fs::remove_file(path)?;
        }
        Ok::<(), Error>(())
    })?;
    let entry = TrashEntry {
        id,
        name,
        kind: kind.to_string(),
        original_dir: path.parent().map(|p| p.display().to_string()).unwrap_or_default(),
        deleted_at: (now_ms() / 1000) as u64,
    };
    let mut index = trash_index(paths, inst);
    index.insert(0, entry.clone());
    save_trash_index(paths, inst, &index)?;
    Ok(entry)
}

pub fn list_trash(paths: &Paths, inst: &Instance) -> Vec<TrashEntry> {
    trash_index(paths, inst)
}

/// Puts a trashed item back where it was (never over an existing file).
pub fn restore_from_trash(paths: &Paths, inst: &Instance, id: &str) -> Result<String> {
    let mut index = trash_index(paths, inst);
    let pos = index.iter().position(|e| e.id == id).ok_or_else(|| Error::msg("Ese elemento ya no está en la papelera."))?;
    let entry = index[pos].clone();
    let target = PathBuf::from(&entry.original_dir).join(&entry.name);
    if target.exists() {
        return Err(Error::msg(format!("Ya existe «{}» en su carpeta original.", entry.name)));
    }
    std::fs::create_dir_all(&entry.original_dir)?;
    std::fs::rename(trash_dir(paths, inst).join(&entry.id), &target)?;
    index.remove(pos);
    save_trash_index(paths, inst, &index)?;
    Ok(entry.name)
}

// ---- mods ---------------------------------------------------------------------------------------

/// Enables (`foo.jar`) or disables (`foo.jar.disabled`) a mod; only in the folder Cobalmoon manages.
pub fn set_mod_enabled(inst: &Instance, paths: &Paths, file: &Path, enabled: bool) -> Result<String> {
    let file = inside(&inst.mods_target(paths), file)
        .map_err(|_| Error::msg("Cobalmoon solo activa o desactiva los mods que gestiona; este pertenece a tu instalación original."))?;
    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let base = name.strip_suffix(".disabled").unwrap_or(&name).to_string();
    let new_name = if enabled { base } else { format!("{base}.disabled") };
    if new_name == name {
        return Ok(name);
    }
    let target = file.with_file_name(&new_name);
    if target.exists() {
        return Err(Error::msg(format!("Ya existe «{new_name}»: quita uno de los dos primero.")));
    }
    std::fs::rename(&file, &target)?;
    Ok(new_name)
}

/// What Modrinth knows about an installed mod.
#[derive(Debug, Clone, Serialize, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ModStatus {
    pub path: String,
    pub project_id: Option<String>,
    pub current_version: Option<String>,
    /// Newer version for this profile's Minecraft version, if any.
    pub update: Option<String>,
    /// False when the installed file does not list this profile's Minecraft version (or not Fabric).
    pub compatible: Option<bool>,
    pub note: Option<String>,
}

/// Pure part of the status check (testable): compares the installed version with the newest one.
pub fn mod_status(path: &str, mc: &str, current: Option<&Version>, latest: Option<&Version>) -> ModStatus {
    let mut s = ModStatus { path: path.to_string(), ..Default::default() };
    if let Some(cur) = current {
        s.project_id = Some(cur.project_id.clone());
        s.current_version = Some(cur.version_number.clone());
        if !cur.game_versions.is_empty() {
            let fits = cur.game_versions.iter().any(|v| v == mc);
            let fabric = cur.loaders.is_empty() || cur.loaders.iter().any(|l| l == "fabric" || l == "quilt");
            s.compatible = Some(fits && fabric);
            if !fabric {
                s.note = Some("No es un mod de Fabric.".into());
            } else if !fits {
                s.note = Some(format!("Esta versión no declara compatibilidad con Minecraft {mc}."));
            }
        }
    }
    if let (Some(cur), Some(new)) = (current, latest) {
        if new.id != cur.id {
            s.update = Some(new.version_number.clone());
        }
    }
    s
}

/// Checks every mod of the profile against Modrinth: updates and declared compatibility.
pub async fn check_mods(api: &Modrinth, inst: &Instance, paths: &Paths) -> Result<Vec<ModStatus>> {
    let files: Vec<(String, String)> = crate::mods::list(inst, paths)
        .into_iter()
        .filter_map(|m| std::fs::read(&m.path).ok().map(|b| (m.path, crate::download::sha512_hex(&b))))
        .collect();
    let hashes: Vec<String> = files.iter().map(|(_, h)| h.clone()).collect();
    let current = api.identify(&hashes).await?;
    let latest = api.latest_for_hashes(&hashes, "fabric", &inst.mc_version).await.unwrap_or_default();
    Ok(files.iter().map(|(path, h)| mod_status(path, &inst.mc_version, current.get(h), latest.get(h))).collect())
}

/// Replaces a mod with its newest version: the new file is downloaded and verified first, then the old one
/// goes to the trash. A failed download leaves the profile exactly as it was.
pub async fn update_mod(http: &reqwest::Client, inst: &Instance, paths: &Paths, file: &Path) -> Result<String> {
    let dir = inst.mods_target(paths);
    let file = inside(&dir, file).map_err(|_| Error::msg("Cobalmoon solo actualiza los mods que gestiona."))?;
    let bytes = std::fs::read(&file)?;
    let hash = crate::download::sha512_hex(&bytes);
    let api = Modrinth::new(http.clone());
    let latest = api.latest_for_hashes(std::slice::from_ref(&hash), "fabric", &inst.mc_version).await?;
    let v = latest.get(&hash).ok_or_else(|| Error::msg("Modrinth no tiene una versión más nueva para este perfil."))?;
    let f = v.primary_file().ok_or_else(|| Error::msg("Esa versión no tiene archivos."))?;
    if !crate::modrinth::allowed_url(&f.url) {
        return Err(Error::msg("La descarga no viene de un servidor de confianza."));
    }
    let disabled = file.to_string_lossy().ends_with(".disabled");
    let name = safe_file_name(&f.filename)?;
    let target_name = if disabled { format!("{name}.disabled") } else { name.clone() };
    let tmp_target = dir.join(format!("{name}.cobalmoon-new"));
    crate::download::fetch(http, &crate::download::Download { url: f.url.clone(), path: tmp_target.clone(), sha512: Some(f.hashes.sha512.clone()), size: Some(f.size), ..Default::default() }).await?;
    move_to_trash(paths, inst, &file, "mod")?;
    std::fs::rename(&tmp_target, dir.join(&target_name))?;
    Ok(target_name)
}

// ---- resource packs -----------------------------------------------------------------------------

#[derive(Debug, Clone, Serialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PackEntry {
    pub file_name: String,
    pub path: String,
    pub enabled: bool,
    pub folder: bool,
    pub size: u64,
    /// False for installations used in place (read-only).
    pub editable: bool,
}

fn options_file(inst: &Instance, paths: &Paths) -> PathBuf {
    inst.game_dir(paths).join("options.txt")
}

/// The `resourcePacks` list of options.txt (e.g. `["vanilla","file/Faithful.zip"]`).
pub fn parse_resource_packs(options: &str) -> Vec<String> {
    options
        .lines()
        .find_map(|l| l.strip_prefix("resourcePacks:"))
        .and_then(|v| serde_json::from_str::<Vec<String>>(v.trim()).ok())
        .unwrap_or_default()
}

/// Returns options.txt with the pack enabled (added on top, i.e. last) or disabled; other lines untouched.
pub fn with_pack(options: &str, pack: &str, enabled: bool) -> String {
    let key = format!("file/{pack}");
    let mut list = parse_resource_packs(options);
    list.retain(|p| p != &key);
    if enabled {
        if list.is_empty() {
            list.push("vanilla".into());
        }
        list.push(key);
    }
    let line = format!("resourcePacks:{}", serde_json::to_string(&list).unwrap_or_else(|_| "[]".into()));
    let mut found = false;
    let mut out: Vec<String> = options
        .lines()
        .map(|l| {
            if l.starts_with("resourcePacks:") {
                found = true;
                line.clone()
            } else {
                l.to_string()
            }
        })
        .collect();
    if !found {
        out.push(line);
    }
    let mut text = out.join("\n");
    text.push('\n');
    text
}

pub fn list_packs(inst: &Instance, paths: &Paths) -> Vec<PackEntry> {
    let dir = inst.game_dir(paths).join("resourcepacks");
    let enabled = std::fs::read_to_string(options_file(inst, paths)).map(|s| parse_resource_packs(&s)).unwrap_or_default();
    let mut out: Vec<PackEntry> = std::fs::read_dir(&dir)
        .map(|r| {
            r.filter_map(|e| e.ok())
                .filter_map(|e| {
                    let path = e.path();
                    let name = e.file_name().to_string_lossy().into_owned();
                    let folder = path.is_dir();
                    if !folder && !name.to_lowercase().ends_with(".zip") {
                        return None;
                    }
                    let size = e.metadata().map(|m| m.len()).unwrap_or(0);
                    Some(PackEntry { enabled: enabled.contains(&format!("file/{name}")), file_name: name, path: path.display().to_string(), folder, size, editable: inst.managed })
                })
                .collect()
        })
        .unwrap_or_default();
    out.sort_by(|a, b| b.enabled.cmp(&a.enabled).then(a.file_name.to_lowercase().cmp(&b.file_name.to_lowercase())));
    out
}

/// Enables or disables a pack in options.txt (backed up first).
pub fn set_pack_enabled(inst: &Instance, paths: &Paths, name: &str, enabled: bool) -> Result<()> {
    require_managed(inst)?;
    let name = safe_file_name(name)?;
    if !inst.game_dir(paths).join("resourcepacks").join(&name).exists() {
        return Err(Error::msg("Ese paquete ya no está en la carpeta del perfil."));
    }
    let file = options_file(inst, paths);
    let current = std::fs::read_to_string(&file).unwrap_or_default();
    if file.exists() {
        backup_file(paths, inst, &file, "options.txt")?;
    }
    write_atomic(&file, with_pack(&current, &name, enabled).as_bytes())
}

/// Adds a .zip resource pack picked by the player (checked to contain pack.mcmeta).
pub fn add_pack_file(inst: &Instance, paths: &Paths, src: &Path) -> Result<String> {
    require_managed(inst)?;
    let name = src.file_name().map(|n| n.to_string_lossy().into_owned()).ok_or_else(|| Error::msg("archivo no válido"))?;
    if !name.to_lowercase().ends_with(".zip") {
        return Err(Error::msg("Los paquetes de recursos son archivos .zip."));
    }
    let f = std::fs::File::open(src)?;
    let mut zip = zip::ZipArchive::new(f).map_err(|_| Error::msg("El archivo no es un .zip válido."))?;
    if zip.by_name("pack.mcmeta").is_err() {
        return Err(Error::msg("Ese .zip no es un paquete de recursos (no tiene pack.mcmeta)."));
    }
    let dir = inst.game_dir(paths).join("resourcepacks");
    std::fs::create_dir_all(&dir)?;
    let target = dir.join(&name);
    if target.exists() {
        return Err(Error::msg(format!("Ya tienes «{name}» en este perfil.")));
    }
    std::fs::copy(src, &target)?;
    Ok(name)
}

pub fn remove_pack(inst: &Instance, paths: &Paths, name: &str) -> Result<TrashEntry> {
    require_managed(inst)?;
    let name = safe_file_name(name)?;
    let dir = inst.game_dir(paths).join("resourcepacks");
    let path = dir.join(&name);
    if !path.exists() {
        return Err(Error::msg("Ese paquete ya no está en la carpeta del perfil."));
    }
    // Disable it first so the game does not look for a missing pack.
    if parse_resource_packs(&std::fs::read_to_string(options_file(inst, paths)).unwrap_or_default()).contains(&format!("file/{name}")) {
        set_pack_enabled(inst, paths, &name, false)?;
    }
    move_to_trash(paths, inst, &path, "resourcepack")
}

/// Downloads the newest version of a Modrinth resource pack (verified) into the profile.
pub async fn install_pack(http: &reqwest::Client, inst: &Instance, paths: &Paths, project: &str) -> Result<String> {
    require_managed(inst)?;
    let api = Modrinth::new(http.clone());
    let v = api
        .latest_pack(project, &inst.mc_version)
        .await?
        .ok_or_else(|| Error::msg(format!("Este paquete no tiene versión para Minecraft {}.", inst.mc_version)))?;
    let f = v.primary_file().ok_or_else(|| Error::msg("Esa versión no tiene archivos."))?;
    if !crate::modrinth::allowed_url(&f.url) {
        return Err(Error::msg("La descarga no viene de un servidor de confianza."));
    }
    let name = safe_file_name(&f.filename)?;
    let target = inst.game_dir(paths).join("resourcepacks").join(&name);
    crate::download::fetch(http, &crate::download::Download { url: f.url.clone(), path: target, sha512: Some(f.hashes.sha512.clone()), size: Some(f.size), ..Default::default() }).await?;
    Ok(name)
}

// ---- configuration files ------------------------------------------------------------------------

#[derive(Debug, Clone, Serialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ConfigFile {
    /// Relative to the config folder, with forward slashes.
    pub path: String,
    pub format: String,
    pub size: u64,
    pub modified: u64,
}

#[derive(Debug, Clone, Serialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct BackupEntry {
    pub id: String,
    pub created: u64,
    pub size: u64,
}

fn config_dir(inst: &Instance, paths: &Paths) -> PathBuf {
    inst.game_dir(paths).join("config")
}

fn format_of(path: &str) -> String {
    Path::new(path).extension().map(|e| e.to_string_lossy().to_lowercase()).unwrap_or_default()
}

pub fn list_configs(inst: &Instance, paths: &Paths) -> Vec<ConfigFile> {
    fn walk(base: &Path, dir: &Path, depth: usize, out: &mut Vec<ConfigFile>) {
        let Ok(rd) = std::fs::read_dir(dir) else { return };
        for e in rd.flatten() {
            if out.len() >= MAX_CONFIG_FILES {
                return;
            }
            let p = e.path();
            let Ok(meta) = e.metadata() else { continue };
            if meta.is_dir() {
                if depth < 4 {
                    walk(base, &p, depth + 1, out);
                }
                continue;
            }
            let rel = p.strip_prefix(base).map(|r| r.to_string_lossy().replace('\\', "/")).unwrap_or_default();
            let format = format_of(&rel);
            if CONFIG_EXTENSIONS.contains(&format.as_str()) && meta.len() <= MAX_CONFIG_BYTES {
                let modified = meta.modified().ok().and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok()).map(|d| d.as_secs()).unwrap_or(0);
                out.push(ConfigFile { path: rel, format, size: meta.len(), modified });
            }
        }
    }
    let base = config_dir(inst, paths);
    let mut out = Vec::new();
    walk(&base, &base, 0, &mut out);
    out.sort_by(|a, b| a.path.to_lowercase().cmp(&b.path.to_lowercase()));
    out
}

/// Resolves a path from the UI inside the config folder (no `..`, no absolute paths, no links out).
fn config_path(inst: &Instance, paths: &Paths, rel: &str) -> Result<PathBuf> {
    let safe = safe_relative(rel).ok_or_else(|| Error::msg("Ruta de configuración no válida."))?;
    if !CONFIG_EXTENSIONS.contains(&format_of(rel).as_str()) {
        return Err(Error::msg("Ese tipo de archivo no se edita desde aquí."));
    }
    let base = config_dir(inst, paths);
    let path = base.join(safe);
    if let (Ok(b), Ok(p)) = (base.canonicalize(), path.canonicalize()) {
        if !p.starts_with(&b) {
            return Err(Error::msg("Ruta de configuración no válida."));
        }
    }
    Ok(path)
}

pub fn read_config(inst: &Instance, paths: &Paths, rel: &str) -> Result<String> {
    let path = config_path(inst, paths, rel)?;
    let meta = std::fs::metadata(&path).map_err(|_| Error::msg("Ese archivo ya no existe."))?;
    if meta.len() > MAX_CONFIG_BYTES {
        return Err(Error::msg("El archivo es demasiado grande para editarlo aquí."));
    }
    let bytes = std::fs::read(&path)?;
    String::from_utf8(bytes).map_err(|_| Error::msg("El archivo no es texto (o no está en UTF-8); no se puede editar aquí."))
}

/// Checks the text before saving. JSON is parsed for real; TOML and .properties get line checks that catch
/// the usual mistakes (missing `=`, unclosed quotes or brackets). Returns a readable message with the line.
pub fn validate_config(format: &str, text: &str) -> std::result::Result<(), String> {
    match format {
        "json" => serde_json::from_str::<serde_json::Value>(text)
            .map(|_| ())
            .map_err(|e| format!("JSON no válido en la línea {}, columna {}: {}", e.line(), e.column(), json_reason(&e))),
        "toml" => validate_toml(text),
        "properties" | "cfg" | "ini" | "conf" => validate_key_values(text),
        _ => Ok(()),
    }
}

fn json_reason(e: &serde_json::Error) -> &'static str {
    use serde_json::error::Category;
    match e.classify() {
        Category::Eof => "el archivo termina antes de tiempo (¿falta una llave o un corchete de cierre?)",
        Category::Syntax => "hay un error de sintaxis (revisa comas, comillas y llaves)",
        _ => "el contenido no es válido",
    }
}

fn validate_toml(text: &str) -> std::result::Result<(), String> {
    let mut open_multiline: Option<&str> = None;
    for (i, raw) in text.lines().enumerate() {
        let n = i + 1;
        if let Some(delim) = open_multiline {
            if raw.contains(delim) {
                open_multiline = None;
            }
            continue;
        }
        let line = strip_comment(raw).trim();
        if line.is_empty() {
            continue;
        }
        if line.starts_with('[') {
            if !line.ends_with(']') {
                return Err(format!("Línea {n}: falta el «]» que cierra la sección."));
            }
            continue;
        }
        let Some((key, value)) = line.split_once('=') else {
            return Err(format!("Línea {n}: se esperaba «clave = valor»."));
        };
        if key.trim().is_empty() {
            return Err(format!("Línea {n}: falta el nombre de la clave antes del «=»."));
        }
        let value = value.trim();
        if value.is_empty() {
            return Err(format!("Línea {n}: falta el valor después del «=»."));
        }
        for delim in ["\"\"\"", "'''"] {
            if value.starts_with(delim) && value.matches(delim).count() == 1 {
                open_multiline = Some(delim);
            }
        }
        if open_multiline.is_none() {
            let quotes = value.chars().filter(|&c| c == '"').count() - value.matches("\\\"").count();
            if quotes % 2 != 0 {
                return Err(format!("Línea {n}: hay unas comillas sin cerrar."));
            }
            let balance = |o: char, c: char| value.chars().filter(|&x| x == o).count() as i64 - value.chars().filter(|&x| x == c).count() as i64;
            if !value.starts_with('"') && (balance('[', ']') != 0 || balance('{', '}') != 0) {
                return Err(format!("Línea {n}: hay corchetes o llaves sin cerrar (las listas deben ir en una sola línea)."));
            }
        }
    }
    if open_multiline.is_some() {
        return Err("Hay un texto multilínea sin cerrar al final del archivo.".into());
    }
    Ok(())
}

fn strip_comment(line: &str) -> &str {
    let mut in_str = false;
    for (i, c) in line.char_indices() {
        match c {
            '"' => in_str = !in_str,
            '#' if !in_str => return &line[..i],
            _ => {}
        }
    }
    line
}

fn validate_key_values(text: &str) -> std::result::Result<(), String> {
    for (i, raw) in text.lines().enumerate() {
        let line = raw.trim();
        if line.is_empty() || line.starts_with('#') || line.starts_with('!') || line.starts_with(';') || line.starts_with('[') {
            continue;
        }
        if !line.contains('=') && !line.contains(':') {
            return Err(format!("Línea {}: se esperaba «clave=valor».", i + 1));
        }
    }
    Ok(())
}

fn backups_dir(paths: &Paths, inst: &Instance, rel: &str) -> PathBuf {
    paths.root.join("backups").join(&inst.id).join(rel.replace(['/', '\\'], "__"))
}

/// Stores a timestamped copy of `file` and keeps the newest `MAX_BACKUPS_PER_FILE`.
fn backup_file(paths: &Paths, inst: &Instance, file: &Path, rel: &str) -> Result<BackupEntry> {
    let dir = backups_dir(paths, inst, rel);
    std::fs::create_dir_all(&dir)?;
    let id = format!("{}", now_ms());
    let target = dir.join(&id);
    std::fs::copy(file, &target)?;
    let mut all = list_backup_ids(&dir);
    all.sort();
    while all.len() > MAX_BACKUPS_PER_FILE {
        let _ = std::fs::remove_file(dir.join(all.remove(0)));
    }
    Ok(BackupEntry { created: (id.parse::<u128>().unwrap_or(0) / 1000) as u64, size: std::fs::metadata(&target).map(|m| m.len()).unwrap_or(0), id })
}

fn list_backup_ids(dir: &Path) -> Vec<String> {
    std::fs::read_dir(dir)
        .map(|r| r.filter_map(|e| e.ok()).map(|e| e.file_name().to_string_lossy().into_owned()).filter(|n| n.chars().all(|c| c.is_ascii_digit())).collect())
        .unwrap_or_default()
}

pub fn list_backups(paths: &Paths, inst: &Instance, rel: &str) -> Vec<BackupEntry> {
    let dir = backups_dir(paths, inst, rel);
    let mut ids = list_backup_ids(&dir);
    ids.sort_by(|a, b| b.cmp(a));
    ids.into_iter()
        .map(|id| BackupEntry { created: (id.parse::<u128>().unwrap_or(0) / 1000) as u64, size: std::fs::metadata(dir.join(&id)).map(|m| m.len()).unwrap_or(0), id })
        .collect()
}

/// Validates, backs up the current file and writes the new text atomically.
pub fn save_config(inst: &Instance, paths: &Paths, rel: &str, text: &str) -> Result<Option<BackupEntry>> {
    require_managed(inst)?;
    let path = config_path(inst, paths, rel)?;
    if text.len() as u64 > MAX_CONFIG_BYTES {
        return Err(Error::msg("El texto es demasiado largo."));
    }
    validate_config(&format_of(rel), text).map_err(Error::msg)?;
    let backup = if path.exists() { Some(backup_file(paths, inst, &path, rel)?) } else { None };
    write_atomic(&path, text.as_bytes())?;
    Ok(backup)
}

/// Restores a backup (the current file is backed up first, so restoring can itself be undone).
pub fn restore_backup(inst: &Instance, paths: &Paths, rel: &str, id: &str) -> Result<()> {
    require_managed(inst)?;
    if id.is_empty() || !id.chars().all(|c| c.is_ascii_digit()) {
        return Err(Error::msg("Copia de seguridad no válida."));
    }
    let path = config_path(inst, paths, rel)?;
    let src = backups_dir(paths, inst, rel).join(id);
    let bytes = std::fs::read(&src).map_err(|_| Error::msg("Esa copia de seguridad ya no existe."))?;
    if path.exists() {
        backup_file(paths, inst, &path, rel)?;
    }
    write_atomic(&path, &bytes)
}

/// Snapshot of mods counts for the overview.
pub fn summary(inst: &Instance, paths: &Paths) -> HashMap<&'static str, usize> {
    let mods = crate::mods::list(inst, paths);
    HashMap::from([
        ("mods", mods.len()),
        ("modsEnabled", mods.iter().filter(|m| m.enabled).count()),
        ("packs", list_packs(inst, paths).len()),
        ("packsEnabled", list_packs(inst, paths).iter().filter(|p| p.enabled).count()),
        ("configs", list_configs(inst, paths).len()),
        ("trash", list_trash(paths, inst).len()),
    ])
}

#[cfg(test)]
mod tests {
    use super::*;

    fn setup(managed: bool) -> (tempfile::TempDir, Paths, Instance) {
        let tmp = tempfile::tempdir().unwrap();
        let paths = Paths::new(tmp.path().join("data"));
        let game = tmp.path().join("game");
        std::fs::create_dir_all(game.join("mods")).unwrap();
        std::fs::create_dir_all(game.join("resourcepacks")).unwrap();
        std::fs::create_dir_all(game.join("config/sub")).unwrap();
        let inst = Instance {
            id: "p".into(),
            name: "P".into(),
            mc_version: "26.3".into(),
            loader_version: None,
            cobalmoon: true,
            game_dir: Some(game.display().to_string()),
            memory_mb: None,
            jvm_args: vec![],
            server: None,
            source: None,
            managed,
            unsupported_loader: None,
            last_played: None,
        };
        (tmp, paths, inst)
    }

    fn v(id: &str, games: &[&str], loaders: &[&str]) -> Version {
        Version {
            id: id.into(),
            project_id: "proj".into(),
            version_number: format!("v{id}"),
            version_type: "release".into(),
            files: vec![],
            dependencies: vec![],
            game_versions: games.iter().map(|s| s.to_string()).collect(),
            loaders: loaders.iter().map(|s| s.to_string()).collect(),
        }
    }

    #[test]
    fn toggles_mods_by_renaming() {
        let (_t, paths, inst) = setup(true);
        let jar = inst.game_dir(&paths).join("mods/sodium.jar");
        std::fs::write(&jar, b"x").unwrap();
        assert_eq!(set_mod_enabled(&inst, &paths, &jar, false).unwrap(), "sodium.jar.disabled");
        let off = inst.game_dir(&paths).join("mods/sodium.jar.disabled");
        assert!(off.exists() && !jar.exists());
        assert_eq!(set_mod_enabled(&inst, &paths, &off, true).unwrap(), "sodium.jar");
        assert!(jar.exists());
    }

    #[test]
    fn never_toggles_files_of_an_in_place_installation() {
        let (_t, paths, inst) = setup(false);
        let jar = inst.game_dir(&paths).join("mods/theirs.jar");
        std::fs::write(&jar, b"x").unwrap();
        assert!(set_mod_enabled(&inst, &paths, &jar, false).is_err());
        assert!(jar.exists());
        assert!(save_config(&inst, &paths, "a.json", "{}").is_err());
    }

    #[test]
    fn trash_keeps_files_restorable() {
        let (_t, paths, inst) = setup(true);
        let jar = inst.game_dir(&paths).join("mods/a.jar");
        std::fs::write(&jar, b"abc").unwrap();
        let entry = move_to_trash(&paths, &inst, &jar, "mod").unwrap();
        assert!(!jar.exists());
        assert_eq!(list_trash(&paths, &inst).len(), 1);
        assert_eq!(restore_from_trash(&paths, &inst, &entry.id).unwrap(), "a.jar");
        assert_eq!(std::fs::read(&jar).unwrap(), b"abc");
        assert!(list_trash(&paths, &inst).is_empty());
    }

    #[test]
    fn status_flags_updates_and_incompatibility() {
        let cur = v("1", &["26.3"], &["fabric"]);
        let newer = v("2", &["26.3"], &["fabric"]);
        let s = mod_status("m.jar", "26.3", Some(&cur), Some(&newer));
        assert_eq!((s.update.as_deref(), s.compatible), (Some("v2"), Some(true)));
        let s = mod_status("m.jar", "26.3", Some(&cur), Some(&cur));
        assert_eq!(s.update, None);
        let old = v("1", &["1.21.11"], &["fabric"]);
        let s = mod_status("m.jar", "26.3", Some(&old), None);
        assert_eq!(s.compatible, Some(false));
        assert!(s.note.unwrap().contains("26.3"));
        let forge = v("1", &["26.3"], &["neoforge"]);
        assert_eq!(mod_status("m.jar", "26.3", Some(&forge), None).compatible, Some(false));
        assert_eq!(mod_status("m.jar", "26.3", None, None), ModStatus { path: "m.jar".into(), ..Default::default() });
    }

    #[test]
    fn options_resource_pack_list_round_trips() {
        let opts = "fov:0.5\nresourcePacks:[\"vanilla\",\"file/A.zip\"]\nlang:es_es\n";
        assert_eq!(parse_resource_packs(opts), vec!["vanilla", "file/A.zip"]);
        let on = with_pack(opts, "B.zip", true);
        assert_eq!(parse_resource_packs(&on), vec!["vanilla", "file/A.zip", "file/B.zip"]);
        assert!(on.contains("fov:0.5") && on.contains("lang:es_es"), "other options untouched");
        let off = with_pack(&on, "A.zip", false);
        assert_eq!(parse_resource_packs(&off), vec!["vanilla", "file/B.zip"]);
        assert_eq!(parse_resource_packs(&with_pack("", "C.zip", true)), vec!["vanilla", "file/C.zip"]);
    }

    #[test]
    fn enabling_a_pack_backs_up_options_and_lists_it() {
        let (_t, paths, inst) = setup(true);
        let game = inst.game_dir(&paths);
        std::fs::write(game.join("resourcepacks/Pack.zip"), b"zip").unwrap();
        std::fs::write(game.join("options.txt"), "fov:0.5\n").unwrap();
        set_pack_enabled(&inst, &paths, "Pack.zip", true).unwrap();
        let packs = list_packs(&inst, &paths);
        assert_eq!(packs.len(), 1);
        assert!(packs[0].enabled);
        assert_eq!(list_backups(&paths, &inst, "options.txt").len(), 1);
        assert!(set_pack_enabled(&inst, &paths, "../evil", true).is_err());
        assert!(set_pack_enabled(&inst, &paths, "Missing.zip", true).is_err());
        let trashed = remove_pack(&inst, &paths, "Pack.zip").unwrap();
        assert_eq!(trashed.kind, "resourcepack");
        assert!(!parse_resource_packs(&std::fs::read_to_string(game.join("options.txt")).unwrap()).contains(&"file/Pack.zip".to_string()));
    }

    #[test]
    fn config_files_are_listed_validated_backed_up_and_restored() {
        let (_t, paths, inst) = setup(true);
        let cfg = inst.game_dir(&paths).join("config");
        std::fs::write(cfg.join("sodium.json"), r#"{"a":1}"#).unwrap();
        std::fs::write(cfg.join("sub/xaero.toml"), "x = 1\n").unwrap();
        std::fs::write(cfg.join("image.png"), b"png").unwrap();
        let files: Vec<String> = list_configs(&inst, &paths).into_iter().map(|f| f.path).collect();
        assert_eq!(files, vec!["sodium.json", "sub/xaero.toml"]);

        let err = save_config(&inst, &paths, "sodium.json", r#"{"a":1,}"#).unwrap_err().to_string();
        assert!(err.contains("línea 1"), "{err}");
        assert_eq!(read_config(&inst, &paths, "sodium.json").unwrap(), r#"{"a":1}"#, "invalid text never written");

        let backup = save_config(&inst, &paths, "sodium.json", r#"{"a":2}"#).unwrap().unwrap();
        assert_eq!(read_config(&inst, &paths, "sodium.json").unwrap(), r#"{"a":2}"#);
        restore_backup(&inst, &paths, "sodium.json", &backup.id).unwrap();
        assert_eq!(read_config(&inst, &paths, "sodium.json").unwrap(), r#"{"a":1}"#);
        assert_eq!(list_backups(&paths, &inst, "sodium.json").len(), 2, "restoring backed up the newer text too");

        assert!(read_config(&inst, &paths, "../options.txt").is_err());
        assert!(read_config(&inst, &paths, "image.png").is_err());
    }

    #[test]
    fn toml_and_properties_checks_explain_the_line() {
        assert!(validate_config("toml", "[general]\nenabled = true # on\nname = \"x # y\"\nlist = [1, 2]\n").is_ok());
        assert!(validate_config("toml", "a = \"\"\"\nmulti\n\"\"\"\n").is_ok());
        assert!(validate_config("toml", "[general\n").unwrap_err().contains("Línea 1"));
        assert!(validate_config("toml", "ok = 1\nbroken\n").unwrap_err().contains("Línea 2"));
        assert!(validate_config("toml", "name = \"open\n").unwrap_err().contains("comillas"));
        assert!(validate_config("properties", "# c\nkey=value\nother: 2\n").is_ok());
        assert!(validate_config("properties", "key=value\njunk\n").unwrap_err().contains("Línea 2"));
        assert!(validate_config("json5", "{ anything }").is_ok(), "formats without a checker are not blocked");
    }
}
