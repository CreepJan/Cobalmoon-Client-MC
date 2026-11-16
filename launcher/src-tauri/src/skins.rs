//! Skin selector: the player's current skin, Mojang's default skins, any player's skin by name, uploaded
//! PNG files and a local library — and applying one to the account through Mojang's official API.
//!
//! Only official endpoints are used: `api.minecraftservices.com` (needs the account's Minecraft token, which
//! stays in the launcher), and the public `api.mojang.com` / `sessionserver.mojang.com` lookups (no token).
//! Skin images are only ever downloaded from `textures.minecraft.net`.

use crate::download::sha1_hex;
use crate::error::{Error, Result};
use base64::Engine;
use serde::{Deserialize, Serialize};
use std::io::Read;
use std::path::{Path, PathBuf};

const PROFILE_URL: &str = "https://api.minecraftservices.com/minecraft/profile";
const SKINS_URL: &str = "https://api.minecraftservices.com/minecraft/profile/skins";
const ACTIVE_SKIN_URL: &str = "https://api.minecraftservices.com/minecraft/profile/skins/active";
const NAME_URL: &str = "https://api.mojang.com/users/profiles/minecraft/";
const SESSION_PROFILE_URL: &str = "https://sessionserver.mojang.com/session/minecraft/profile/";
const TEXTURE_HOST: &str = "textures.minecraft.net";
/// Mojang accepts small PNGs; anything bigger is not a skin.
const MAX_PNG_BYTES: usize = 256 * 1024;
const MAX_LIBRARY: usize = 60;
/// The default skins shipped in the game jar, each in both arm widths.
pub const DEFAULT_SKINS: [&str; 9] = ["steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"];

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Variant {
    /// Wide ("Steve") arms.
    Classic,
    /// Slim ("Alex") arms.
    Slim,
}

impl Variant {
    fn api(self) -> &'static str {
        match self {
            Variant::Classic => "classic",
            Variant::Slim => "slim",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Source {
    Default,
    Player,
    Upload,
    Current,
}

/// A skin as the UI sees it. `id` is the SHA-1 of the PNG, so the same image is never stored twice.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SkinEntry {
    pub id: String,
    pub name: String,
    pub variant: Variant,
    pub source: Source,
    /// Mojang texture URL when known: applying by URL avoids re-uploading the file.
    pub texture_url: Option<String>,
    #[serde(default)]
    pub added: u64,
}

/// A skin plus its image for display (`data:image/png;base64,…`).
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SkinView {
    #[serde(flatten)]
    pub entry: SkinEntry,
    pub png: String,
}

// ---- validation ---------------------------------------------------------------------------------

/// Checks that the bytes are a PNG Minecraft accepts as a skin (64×64, or legacy 64×32).
pub fn validate_png(bytes: &[u8]) -> Result<(u32, u32)> {
    const SIG: [u8; 8] = [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A];
    if bytes.len() > MAX_PNG_BYTES {
        return Err(Error::msg("La imagen es demasiado grande para ser una skin."));
    }
    if bytes.len() < 24 || bytes[..8] != SIG || &bytes[12..16] != b"IHDR" {
        return Err(Error::msg("El archivo no es una imagen PNG."));
    }
    let w = u32::from_be_bytes([bytes[16], bytes[17], bytes[18], bytes[19]]);
    let h = u32::from_be_bytes([bytes[20], bytes[21], bytes[22], bytes[23]]);
    if w != 64 || (h != 64 && h != 32) {
        return Err(Error::msg(format!("Una skin mide 64×64 píxeles (o 64×32); esta mide {w}×{h}.")));
    }
    Ok((w, h))
}

/// Player names: 3-16 letters, digits or underscores (older accounts may have 1-2 characters).
pub fn valid_player_name(name: &str) -> bool {
    !name.is_empty() && name.len() <= 16 && name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
}

/// Only Mojang's texture server is trusted for skin images.
pub fn allowed_texture_url(url: &str) -> bool {
    url::Url::parse(url)
        .map(|u| matches!(u.scheme(), "https" | "http") && u.host_str() == Some(TEXTURE_HOST))
        .unwrap_or(false)
}

pub fn data_url(png: &[u8]) -> String {
    format!("data:image/png;base64,{}", base64::engine::general_purpose::STANDARD.encode(png))
}

/// Decodes the `textures` property of a session profile: (skin URL, arm width).
pub fn parse_textures(property_b64: &str) -> Option<(String, Variant)> {
    let raw = base64::engine::general_purpose::STANDARD.decode(property_b64.trim()).ok()?;
    let v: serde_json::Value = serde_json::from_slice(&raw).ok()?;
    let skin = v.get("textures")?.get("SKIN")?;
    let url = skin.get("url")?.as_str()?.to_string();
    let slim = skin.get("metadata").and_then(|m| m.get("model")).and_then(|m| m.as_str()) == Some("slim");
    Some((url, if slim { Variant::Slim } else { Variant::Classic }))
}

/// Builds the `multipart/form-data` body Mojang's upload endpoint expects (fields `variant` and `file`).
pub fn multipart_body(boundary: &str, variant: Variant, png: &[u8]) -> Vec<u8> {
    let mut b = Vec::with_capacity(png.len() + 256);
    b.extend_from_slice(format!("--{boundary}\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n{}\r\n", variant.api()).as_bytes());
    b.extend_from_slice(format!("--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\nContent-Type: image/png\r\n\r\n").as_bytes());
    b.extend_from_slice(png);
    b.extend_from_slice(format!("\r\n--{boundary}--\r\n").as_bytes());
    b
}

// ---- storage ------------------------------------------------------------------------------------

/// `skins/png/<sha1>.png` holds every image seen (content-addressed); `skins/library.json` lists the saved ones.
#[derive(Debug, Clone)]
pub struct SkinStore {
    root: PathBuf,
}

impl SkinStore {
    pub fn new(root: PathBuf) -> Self {
        Self { root }
    }

    fn png_dir(&self) -> PathBuf { self.root.join("png") }
    fn library_file(&self) -> PathBuf { self.root.join("library.json") }
    fn defaults_file(&self) -> PathBuf { self.root.join("defaults.json") }

    /// Stores the image (validated) and returns its id.
    pub fn put_png(&self, png: &[u8]) -> Result<String> {
        validate_png(png)?;
        let id = sha1_hex(png);
        std::fs::create_dir_all(self.png_dir())?;
        let path = self.png_path(&id)?;
        if !path.exists() {
            std::fs::write(&path, png)?;
        }
        Ok(id)
    }

    pub fn png_path(&self, id: &str) -> Result<PathBuf> {
        if id.len() != 40 || !id.chars().all(|c| c.is_ascii_hexdigit()) {
            return Err(Error::msg("Skin desconocida."));
        }
        Ok(self.png_dir().join(format!("{id}.png")))
    }

    pub fn png(&self, id: &str) -> Result<Vec<u8>> {
        std::fs::read(self.png_path(id)?).map_err(|_| Error::msg("No se encuentra la imagen de esa skin."))
    }

    pub fn view(&self, entry: SkinEntry) -> Result<SkinView> {
        let png = self.png(&entry.id)?;
        Ok(SkinView { entry, png: data_url(&png) })
    }

    pub fn library(&self) -> Vec<SkinEntry> {
        std::fs::read(self.library_file()).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default()
    }

    fn save_library(&self, list: &[SkinEntry]) -> Result<()> {
        std::fs::create_dir_all(&self.root)?;
        std::fs::write(self.library_file(), serde_json::to_vec_pretty(list)?)?;
        Ok(())
    }

    /// Adds (or refreshes) an entry at the front of the library; same image = same entry.
    pub fn remember(&self, mut entry: SkinEntry, now: u64) -> Result<SkinEntry> {
        let mut list = self.library();
        list.retain(|e| e.id != entry.id);
        entry.added = now;
        if entry.source == Source::Current {
            entry.source = Source::Upload;
        }
        list.insert(0, entry.clone());
        list.truncate(MAX_LIBRARY);
        self.save_library(&list)?;
        Ok(entry)
    }

    pub fn forget(&self, id: &str) -> Result<()> {
        let mut list = self.library();
        list.retain(|e| e.id != id);
        self.save_library(&list)
    }

    pub fn defaults(&self) -> Vec<SkinEntry> {
        std::fs::read(self.defaults_file()).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default()
    }

    /// Copies the default skins out of a Minecraft client jar (once).
    pub fn extract_defaults(&self, client_jar: &Path) -> Result<Vec<SkinEntry>> {
        let file = std::fs::File::open(client_jar)?;
        let mut zip = zip::ZipArchive::new(file).map_err(|e| Error::msg(format!("No se pudo leer el juego: {e}")))?;
        let mut out = Vec::new();
        for (folder, variant) in [("wide", Variant::Classic), ("slim", Variant::Slim)] {
            for name in DEFAULT_SKINS {
                let path = format!("assets/minecraft/textures/entity/player/{folder}/{name}.png");
                let Ok(mut f) = zip.by_name(&path) else { continue };
                let mut png = Vec::new();
                f.read_to_end(&mut png)?;
                let id = self.put_png(&png)?;
                let mut label = name.to_string();
                label[..1].make_ascii_uppercase();
                out.push(SkinEntry { id, name: label, variant, source: Source::Default, texture_url: None, added: 0 });
            }
        }
        if out.is_empty() {
            return Err(Error::msg("Esta versión del juego no incluye las skins por defecto."));
        }
        std::fs::create_dir_all(&self.root)?;
        std::fs::write(self.defaults_file(), serde_json::to_vec_pretty(&out)?)?;
        Ok(out)
    }

    /// Finds an entry by id among the library and the defaults.
    pub fn find(&self, id: &str) -> Option<SkinEntry> {
        self.library().into_iter().chain(self.defaults()).find(|e| e.id == id)
    }
}

// ---- network ------------------------------------------------------------------------------------

async fn get_png(http: &reqwest::Client, url: &str) -> Result<Vec<u8>> {
    if !allowed_texture_url(url) {
        return Err(Error::msg("Esa skin no viene del servidor de texturas de Mojang."));
    }
    let resp = http.get(url).send().await?.error_for_status()?;
    let bytes = resp.bytes().await?;
    validate_png(&bytes)?;
    Ok(bytes.to_vec())
}

#[derive(Deserialize)]
struct NameLookup {
    id: String,
    name: String,
}

#[derive(Deserialize)]
struct SessionProfile {
    properties: Vec<Property>,
}

#[derive(Deserialize)]
struct Property {
    name: String,
    value: String,
}

/// Mojang's public lookups are rate limited; say so plainly instead of showing an HTTP error.
fn public_ok(resp: reqwest::Response) -> Result<reqwest::Response> {
    match resp.status().as_u16() {
        200..=299 => Ok(resp),
        429 => Err(Error::msg("Mojang está limitando las búsquedas: espera un minuto y vuelve a intentarlo.")),
        s => Err(Error::msg(format!("Los servidores de Mojang no responden ahora mismo ({s})."))),
    }
}

/// Any player's current skin, by name (public API, no account needed). Returns the entry and its image.
pub async fn lookup_player(http: &reqwest::Client, store: &SkinStore, name: &str) -> Result<SkinView> {
    let name = name.trim();
    if !valid_player_name(name) {
        return Err(Error::msg("Ese nombre de jugador no es válido."));
    }
    let resp = http.get(format!("{NAME_URL}{name}")).send().await?;
    if resp.status() == reqwest::StatusCode::NOT_FOUND || resp.status() == reqwest::StatusCode::NO_CONTENT {
        return Err(Error::msg(format!("No existe ningún jugador llamado «{name}».")));
    }
    let found: NameLookup = public_ok(resp)?.json().await?;
    let profile: SessionProfile = public_ok(http.get(format!("{SESSION_PROFILE_URL}{}", found.id)).send().await?)?.json().await?;
    let textures = profile.properties.iter().find(|p| p.name == "textures").map(|p| p.value.as_str());
    let (url, variant) = textures
        .and_then(parse_textures)
        .ok_or_else(|| Error::msg(format!("{} usa una skin por defecto: búscala en «Por defecto».", found.name)))?;
    let png = get_png(http, &url).await?;
    let id = store.put_png(&png)?;
    Ok(SkinView {
        entry: SkinEntry { id, name: found.name, variant, source: Source::Player, texture_url: Some(url), added: 0 },
        png: data_url(&png),
    })
}

#[derive(Deserialize)]
struct McProfile {
    #[serde(default)]
    skins: Vec<McSkin>,
}

#[derive(Deserialize)]
struct McSkin {
    state: String,
    url: String,
    #[serde(default)]
    variant: String,
}

fn auth_error(status: reqwest::StatusCode) -> Error {
    match status.as_u16() {
        401 => Error::Auth("La sesión de Minecraft ha caducado: vuelve a iniciar sesión.".into()),
        403 => Error::Auth("Mojang no permite cambiar la skin desde este launcher todavía (client ID de Azure sin aprobar).".into()),
        429 => Error::msg("Demasiados cambios seguidos: espera un minuto y vuelve a intentarlo."),
        400 => Error::msg("Mojang ha rechazado la imagen como skin."),
        s => Error::msg(format!("Mojang respondió con un error ({s}).")),
    }
}

/// The account's active skin, read from Mojang (the token never leaves the launcher).
pub async fn current(http: &reqwest::Client, store: &SkinStore, token: &str, player: &str) -> Result<Option<SkinView>> {
    let resp = http.get(PROFILE_URL).bearer_auth(token).send().await?;
    if !resp.status().is_success() {
        return Err(auth_error(resp.status()));
    }
    let profile: McProfile = resp.json().await?;
    let Some(active) = profile.skins.into_iter().find(|s| s.state == "ACTIVE") else { return Ok(None) };
    let png = get_png(http, &active.url).await?;
    let id = store.put_png(&png)?;
    let variant = if active.variant.eq_ignore_ascii_case("slim") { Variant::Slim } else { Variant::Classic };
    Ok(Some(SkinView {
        entry: SkinEntry { id, name: player.to_string(), variant, source: Source::Current, texture_url: Some(active.url), added: 0 },
        png: data_url(&png),
    }))
}

/// Sets the account's skin: by Mojang URL when the image already lives there, otherwise by uploading it.
pub async fn apply(http: &reqwest::Client, store: &SkinStore, token: &str, entry: &SkinEntry, variant: Variant) -> Result<()> {
    let resp = match entry.texture_url.as_deref().filter(|u| allowed_texture_url(u)) {
        Some(url) => {
            http.post(SKINS_URL).bearer_auth(token).json(&serde_json::json!({ "variant": variant.api(), "url": url })).send().await?
        }
        None => {
            let png = store.png(&entry.id)?;
            validate_png(&png)?;
            let boundary = format!("cobalmoon-{}", &sha1_hex(&png)[..16]);
            http.post(SKINS_URL)
                .bearer_auth(token)
                .header(reqwest::header::CONTENT_TYPE, format!("multipart/form-data; boundary={boundary}"))
                .body(multipart_body(&boundary, variant, &png))
                .send()
                .await?
        }
    };
    if resp.status().is_success() { Ok(()) } else { Err(auth_error(resp.status())) }
}

/// Goes back to the default skin Mojang assigns to the account.
pub async fn reset(http: &reqwest::Client, token: &str) -> Result<()> {
    let resp = http.delete(ACTIVE_SKIN_URL).bearer_auth(token).send().await?;
    if resp.status().is_success() { Ok(()) } else { Err(auth_error(resp.status())) }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A minimal valid-looking PNG header of the given size (enough for validation).
    fn png(w: u32, h: u32) -> Vec<u8> {
        let mut b = vec![0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13];
        b.extend_from_slice(b"IHDR");
        b.extend_from_slice(&w.to_be_bytes());
        b.extend_from_slice(&h.to_be_bytes());
        b.extend_from_slice(&[8, 6, 0, 0, 0]);
        b
    }

    fn tmp(name: &str) -> PathBuf {
        let d = std::env::temp_dir().join(format!("cobalmoon-skins-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&d);
        d
    }

    #[test]
    fn accepts_only_skin_sized_pngs() {
        assert_eq!(validate_png(&png(64, 64)).unwrap(), (64, 64));
        assert_eq!(validate_png(&png(64, 32)).unwrap(), (64, 32));
        assert!(validate_png(&png(128, 128)).is_err());
        assert!(validate_png(b"GIF89a not a png at all......").is_err());
        assert!(validate_png(&vec![0u8; MAX_PNG_BYTES + 1]).is_err());
    }

    #[test]
    fn player_names() {
        assert!(valid_player_name("jeb_"));
        assert!(valid_player_name("Notch"));
        assert!(!valid_player_name(""));
        assert!(!valid_player_name("a name"));
        assert!(!valid_player_name("../etc/passwd"));
        assert!(!valid_player_name("seventeen_chars_x"));
    }

    #[test]
    fn only_mojang_texture_urls_are_trusted() {
        assert!(allowed_texture_url("http://textures.minecraft.net/texture/abc123"));
        assert!(allowed_texture_url("https://textures.minecraft.net/texture/abc123"));
        assert!(!allowed_texture_url("https://evil.example/texture/abc123"));
        assert!(!allowed_texture_url("https://textures.minecraft.net.evil.example/x"));
        assert!(!allowed_texture_url("file:///C:/skin.png"));
    }

    #[test]
    fn decodes_the_textures_property() {
        let json = r#"{"timestamp":1,"profileId":"x","profileName":"jeb_","textures":{"SKIN":{"url":"http://textures.minecraft.net/texture/7fd9","metadata":{"model":"slim"}}}}"#;
        let b64 = base64::engine::general_purpose::STANDARD.encode(json);
        assert_eq!(parse_textures(&b64), Some(("http://textures.minecraft.net/texture/7fd9".into(), Variant::Slim)));
        let wide = base64::engine::general_purpose::STANDARD.encode(r#"{"textures":{"SKIN":{"url":"http://textures.minecraft.net/texture/1"}}}"#);
        assert_eq!(parse_textures(&wide).unwrap().1, Variant::Classic);
        let none = base64::engine::general_purpose::STANDARD.encode(r#"{"textures":{}}"#);
        assert_eq!(parse_textures(&none), None);
        assert_eq!(parse_textures("not base64!"), None);
    }

    #[test]
    fn multipart_body_has_both_fields() {
        let body = multipart_body("b0und", Variant::Slim, &png(64, 64));
        let text = String::from_utf8_lossy(&body);
        assert!(text.starts_with("--b0und\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\nslim\r\n"));
        assert!(text.contains("name=\"file\"; filename=\"skin.png\"\r\nContent-Type: image/png"));
        assert!(text.ends_with("\r\n--b0und--\r\n"));
    }

    #[test]
    fn library_dedupes_orders_and_forgets() {
        let store = SkinStore::new(tmp("lib"));
        let a = store.put_png(&png(64, 64)).unwrap();
        let b = store.put_png(&png(64, 32)).unwrap();
        assert_eq!(store.put_png(&png(64, 64)).unwrap(), a, "same image, same id");
        let entry = |id: &str, n: &str| SkinEntry { id: id.into(), name: n.into(), variant: Variant::Classic, source: Source::Upload, texture_url: None, added: 0 };
        store.remember(entry(&a, "A"), 1).unwrap();
        store.remember(entry(&b, "B"), 2).unwrap();
        store.remember(entry(&a, "A again"), 3).unwrap();
        let names: Vec<_> = store.library().into_iter().map(|e| e.name).collect();
        assert_eq!(names, vec!["A again", "B"], "most recent first, no duplicates");
        store.forget(&b).unwrap();
        assert_eq!(store.library().len(), 1);
        assert!(store.png_path("../../secret").is_err(), "ids are hashes, never paths");
    }

    #[test]
    fn current_skins_are_saved_as_uploads() {
        let store = SkinStore::new(tmp("cur"));
        let id = store.put_png(&png(64, 64)).unwrap();
        let e = SkinEntry { id, name: "Me".into(), variant: Variant::Slim, source: Source::Current, texture_url: None, added: 0 };
        assert_eq!(store.remember(e, 5).unwrap().source, Source::Upload);
    }

    #[test]
    fn extracts_default_skins_from_a_game_jar() {
        let dir = tmp("jar");
        std::fs::create_dir_all(&dir).unwrap();
        let jar = dir.join("client.jar");
        {
            let mut z = zip::ZipWriter::new(std::fs::File::create(&jar).unwrap());
            let opts = zip::write::SimpleFileOptions::default();
            z.start_file("assets/minecraft/textures/entity/player/wide/steve.png", opts).unwrap();
            std::io::Write::write_all(&mut z, &png(64, 64)).unwrap();
            z.start_file("assets/minecraft/textures/entity/player/slim/alex.png", opts).unwrap();
            std::io::Write::write_all(&mut z, &png(64, 32)).unwrap();
            z.finish().unwrap();
        }
        let store = SkinStore::new(dir.join("skins"));
        let found = store.extract_defaults(&jar).unwrap();
        assert_eq!(found.len(), 2);
        assert_eq!((found[0].name.as_str(), found[0].variant), ("Steve", Variant::Classic));
        assert_eq!((found[1].name.as_str(), found[1].variant), ("Alex", Variant::Slim));
        assert_eq!(store.defaults(), found);
        assert!(store.find(&found[1].id).is_some());
    }
}
