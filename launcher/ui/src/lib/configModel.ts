// Mod configuration files: validation and a "visual" view of their simple options.
//
// Visual editing never rewrites a whole line-based file: for TOML and .properties-style files only the value
// part of the edited line changes, so comments, order and spacing are kept. JSON is re-serialised with the
// file's own indentation. The backend validates again before saving (same rules).

export type FieldType = "bool" | "number" | "string";

export interface Field {
  /** Stable id within the file. */
  id: string;
  key: string;
  /** Section ([x] in TOML/INI) or parent path in JSON. */
  section: string;
  type: FieldType;
  value: boolean | number | string;
  /** Line-based formats: 0-based line index. */
  line?: number;
  /** JSON: path to the value. */
  path?: (string | number)[];
}

const LINE_FORMATS = new Set(["toml", "properties", "cfg", "conf", "ini"]);
const MAX_FIELDS = 400;

export function visualSupported(format: string): boolean {
  return format === "json" || LINE_FORMATS.has(format);
}

// ---- validation ---------------------------------------------------------------------------------

export function validate(format: string, text: string): string | null {
  if (format === "json") {
    try {
      JSON.parse(text);
      return null;
    } catch (e) {
      return `JSON no válido: ${jsonHint(text, e)}`;
    }
  }
  if (format === "toml") return validateToml(text);
  if (format === "properties" || format === "cfg" || format === "ini" || format === "conf") return validateKeyValues(text);
  return null;
}

function jsonHint(text: string, e: unknown): string {
  const msg = e instanceof Error ? e.message : String(e);
  const m = /position (\d+)/.exec(msg);
  if (m) {
    const pos = Number(m[1]);
    const before = text.slice(0, pos);
    const line = before.split("\n").length;
    return `revisa la línea ${line} (comas, comillas y llaves).`;
  }
  if (/end of (json )?input/i.test(msg)) return "el archivo termina antes de tiempo (¿falta una llave o un corchete de cierre?).";
  return "revisa comas, comillas y llaves.";
}

function stripComment(line: string): string {
  let inStr = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (c === '"') inStr = !inStr;
    else if (c === "#" && !inStr) return line.slice(0, i);
  }
  return line;
}

export function validateToml(text: string): string | null {
  const lines = text.split(/\r?\n/);
  let multi: string | null = null;
  for (let i = 0; i < lines.length; i++) {
    const n = i + 1;
    const raw = lines[i];
    if (multi) {
      if (raw.includes(multi)) multi = null;
      continue;
    }
    const line = stripComment(raw).trim();
    if (!line) continue;
    if (line.startsWith("[")) {
      if (!line.endsWith("]")) return `Línea ${n}: falta el «]» que cierra la sección.`;
      continue;
    }
    const eq = line.indexOf("=");
    if (eq < 0) return `Línea ${n}: se esperaba «clave = valor».`;
    if (!line.slice(0, eq).trim()) return `Línea ${n}: falta el nombre de la clave antes del «=».`;
    const value = line.slice(eq + 1).trim();
    if (!value) return `Línea ${n}: falta el valor después del «=».`;
    for (const d of ['"""', "'''"]) {
      if (value.startsWith(d) && value.split(d).length - 1 === 1) multi = d;
    }
    if (!multi) {
      const quotes = (value.match(/"/g)?.length ?? 0) - (value.match(/\\"/g)?.length ?? 0);
      if (quotes % 2 !== 0) return `Línea ${n}: hay unas comillas sin cerrar.`;
      const bal = (o: string, c: string) => value.split(o).length - value.split(c).length;
      if (!value.startsWith('"') && (bal("[", "]") !== 0 || bal("{", "}") !== 0))
        return `Línea ${n}: hay corchetes o llaves sin cerrar (las listas deben ir en una sola línea).`;
    }
  }
  if (multi) return "Hay un texto multilínea sin cerrar al final del archivo.";
  return null;
}

export function validateKeyValues(text: string): string | null {
  const lines = text.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line || "#!;[".includes(line[0])) continue;
    if (!line.includes("=") && !line.includes(":")) return `Línea ${i + 1}: se esperaba «clave=valor».`;
  }
  return null;
}

// ---- visual fields ------------------------------------------------------------------------------

function typeOf(raw: string, toml: boolean): { type: FieldType; value: boolean | number | string } | null {
  const v = raw.trim();
  if (v === "true" || v === "false") return { type: "bool", value: v === "true" };
  if (/^[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?$/.test(v)) return { type: "number", value: Number(v) };
  if (toml) {
    const m = /^"((?:[^"\\]|\\.)*)"$/.exec(v);
    return m ? { type: "string", value: m[1].replace(/\\"/g, '"').replace(/\\\\/g, "\\") } : null;
  }
  return { type: "string", value: v };
}

/** Simple options of a file, or null when the format has no visual view. */
export function fields(format: string, text: string): Field[] | null {
  if (format === "json") return jsonFields(text);
  if (!LINE_FORMATS.has(format)) return null;
  const toml = format === "toml";
  const out: Field[] = [];
  let section = "";
  const lines = text.split(/\r?\n/);
  for (let i = 0; i < lines.length && out.length < MAX_FIELDS; i++) {
    const raw = toml ? stripComment(lines[i]) : lines[i];
    const line = raw.trim();
    if (!line || (!toml && "#!;".includes(line[0]))) continue;
    if (line.startsWith("[") && line.endsWith("]")) {
      section = line.slice(1, -1).trim();
      continue;
    }
    const sep = toml ? line.indexOf("=") : firstSeparator(line);
    if (sep <= 0) continue;
    const key = line.slice(0, sep).trim().replace(/^"|"$/g, "");
    const t = typeOf(line.slice(sep + 1), toml);
    if (t) out.push({ id: `${i}`, key, section, type: t.type, value: t.value, line: i });
  }
  return out;
}

function firstSeparator(line: string): number {
  const a = line.indexOf("=");
  const b = line.indexOf(":");
  if (a < 0) return b;
  if (b < 0) return a;
  return Math.min(a, b);
}

function jsonFields(text: string): Field[] | null {
  let root: unknown;
  try {
    root = JSON.parse(text);
  } catch {
    return null;
  }
  const out: Field[] = [];
  const walk = (node: unknown, path: (string | number)[], depth: number) => {
    if (out.length >= MAX_FIELDS || node === null || typeof node !== "object" || Array.isArray(node) || depth > 3) return;
    for (const [k, v] of Object.entries(node as Record<string, unknown>)) {
      const p = [...path, k];
      if (typeof v === "boolean") out.push({ id: p.join("."), key: k, section: path.join(" › "), type: "bool", value: v, path: p });
      else if (typeof v === "number") out.push({ id: p.join("."), key: k, section: path.join(" › "), type: "number", value: v, path: p });
      else if (typeof v === "string") out.push({ id: p.join("."), key: k, section: path.join(" › "), type: "string", value: v, path: p });
      else walk(v, p, depth + 1);
    }
  };
  walk(root, [], 0);
  return out;
}

function jsonIndent(text: string): string | number {
  const m = /\n([ \t]+)"/.exec(text);
  if (!m) return 2;
  return m[1].startsWith("\t") ? "\t" : m[1].length;
}

function formatScalar(value: boolean | number | string, type: FieldType, toml: boolean): string {
  if (type === "string") return toml ? `"${String(value).replace(/\\/g, "\\\\").replace(/"/g, '\\"')}"` : String(value);
  return String(value);
}

/** Returns the text with one option changed (see the module comment for what is preserved). */
export function applyField(format: string, text: string, field: Field, value: boolean | number | string): string {
  if (format === "json") {
    const root = JSON.parse(text);
    let node = root;
    const path = field.path ?? [];
    for (const k of path.slice(0, -1)) node = node[k];
    node[path[path.length - 1]] = value;
    const trailing = text.endsWith("\n") ? "\n" : "";
    return JSON.stringify(root, null, jsonIndent(text)) + trailing;
  }
  const toml = format === "toml";
  const eol = text.includes("\r\n") ? "\r\n" : "\n";
  const lines = text.split(/\r?\n/);
  const i = field.line ?? -1;
  const line = lines[i];
  if (line === undefined) return text;
  const sep = toml ? line.indexOf("=") : firstSeparator(line);
  const head = line.slice(0, sep + 1);
  const rest = line.slice(sep + 1);
  const lead = /^\s*/.exec(rest)![0];
  const body = toml ? stripComment(rest) : rest;
  const comment = toml ? rest.slice(body.length) : "";
  const gap = toml ? (/\s*$/.exec(body)![0] || (comment ? " " : "")) : "";
  lines[i] = head + lead + formatScalar(value, field.type, toml) + gap + comment;
  return lines.join(eol);
}
