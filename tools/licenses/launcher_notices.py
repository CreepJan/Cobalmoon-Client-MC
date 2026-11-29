# Writes launcher/src-tauri/resources/THIRD-PARTY-NOTICES.txt: every Rust crate and npm package that is compiled into
# the launcher, with its declared license and the license/notice files it ships. Run it after changing dependencies:
#   python tools/licenses/launcher_notices.py
# Needs cargo and the dependencies already downloaded (cargo fetch / a build) and launcher/node_modules (npm ci).
import json
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TAURI = ROOT / "launcher" / "src-tauri"
UI = ROOT / "launcher"
OUT = TAURI / "resources" / "THIRD-PARTY-NOTICES.txt"
NAMES = ("license", "licence", "copying", "notice", "copyright", "unlicense")


def license_files(folder: Path):
    out = []
    for f in sorted(folder.iterdir()):
        if f.is_file() and f.name.lower().startswith(NAMES) and f.stat().st_size < 200_000:
            out.append(f)
    return out


def crates():
    meta = json.loads(subprocess.run(["cargo", "metadata", "--format-version", "1", "--locked"], cwd=TAURI,
                                     capture_output=True, text=True, encoding="utf-8", check=True).stdout)
    nodes = {n["id"]: n for n in meta["resolve"]["nodes"]}
    pkgs = {p["id"]: p for p in meta["packages"]}
    root = meta["resolve"]["root"]
    seen, stack = set(), [root]
    while stack:  # what is compiled into the program: normal dependencies only (not build scripts or tests)
        i = stack.pop()
        if i in seen:
            continue
        seen.add(i)
        for dep in nodes[i]["deps"]:
            if any(k["kind"] is None for k in dep["dep_kinds"]):
                stack.append(dep["pkg"])
    seen.discard(root)
    return sorted((pkgs[i] for i in seen), key=lambda p: (p["name"], p["version"]))


def npm_packages():
    pkg = json.loads((UI / "package.json").read_text(encoding="utf-8"))
    # runtime dependencies, plus svelte: its runtime is compiled into the page
    todo = list(pkg.get("dependencies", {})) + ["svelte"]
    seen = {}
    while todo:
        name = todo.pop()
        folder = UI / "node_modules" / name
        meta_file = folder / "package.json"
        if name in seen or not meta_file.exists():
            continue
        meta = json.loads(meta_file.read_text(encoding="utf-8"))
        seen[name] = (meta, folder)
        todo.extend(meta.get("dependencies", {}))
    return [seen[k] for k in sorted(seen)]


def main():
    parts = ["Cobalmoon Client launcher - third-party notices",
             "=" * 47,
             "",
             "The launcher is licensed under GPL-3.0-or-later. It is built with the following third-party",
             "components; each one's declared license and the license and notice files it ships follow.",
             ""]
    for p in crates():
        parts.append("-" * 78)
        parts.append(f"Rust crate {p['name']} {p['version']}  -  {p.get('license') or 'see license file'}")
        if p.get("repository"):
            parts.append(f"Source: {p['repository']}")
        files = license_files(Path(p["manifest_path"]).parent)
        if not files:
            parts.append("(no license file in the published crate; the declared license above applies)")
        for f in files:
            parts.append(f"--- {f.name}")
            parts.append(f.read_text(encoding="utf-8", errors="replace").rstrip())
        parts.append("")
    for meta, folder in npm_packages():
        lic = meta.get("license") or json.dumps(meta.get("licenses"))
        parts.append("-" * 78)
        parts.append(f"npm package {meta['name']} {meta.get('version', '')}  -  {lic}")
        repo = meta.get("repository")
        if isinstance(repo, dict):
            repo = repo.get("url")
        if repo:
            parts.append(f"Source: {repo}")
        files = license_files(folder)
        if not files:
            parts.append("(no license file in the package; the declared license above applies)")
        for f in files:
            parts.append(f"--- {f.name}")
            parts.append(f.read_text(encoding="utf-8", errors="replace").rstrip())
        parts.append("")
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text("\n".join(parts) + "\n", encoding="utf-8", newline="\n")
    print(OUT, f"{OUT.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
