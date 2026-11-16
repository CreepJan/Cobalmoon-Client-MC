import { describe, expect, it } from "vitest";
import { applyField, fields, validate, visualSupported } from "./configModel";

describe("config validation", () => {
  it("explains JSON mistakes with the line", () => {
    expect(validate("json", '{"a": 1}')).toBeNull();
    expect(validate("json", '{\n  "a": 1,\n}')).toMatch(/JSON no válido/);
    expect(validate("json", '{"a": ')).toMatch(/JSON no válido/);
  });

  it("matches the backend TOML and properties rules", () => {
    expect(validate("toml", '[general]\nenabled = true # on\nname = "x # y"\nlist = [1, 2]\n')).toBeNull();
    expect(validate("toml", '[general\n')).toMatch(/Línea 1/);
    expect(validate("toml", "ok = 1\nbroken\n")).toMatch(/Línea 2/);
    expect(validate("toml", 'name = "open\n')).toMatch(/comillas/);
    expect(validate("properties", "# c\nkey=value\nother: 2\n")).toBeNull();
    expect(validate("properties", "key=value\njunk\n")).toMatch(/Línea 2/);
    expect(validate("txt", "anything goes")).toBeNull();
  });
});

describe("visual fields", () => {
  it("reads typed options from TOML with sections", () => {
    const f = fields("toml", '# comment\n[render]\nfancy = true\ndistance = 12\nname = "Hi"\nlist = [1, 2]\n')!;
    expect(f.map((x) => [x.section, x.key, x.type, x.value])).toEqual([
      ["render", "fancy", "bool", true],
      ["render", "distance", "number", 12],
      ["render", "name", "string", "Hi"],
    ]);
  });

  it("changes only the value of the edited TOML line, keeping comments", () => {
    const text = "[render]\nfancy = true   # pretty\ndistance = 12\n";
    const f = fields("toml", text)!;
    const out = applyField("toml", text, f[0], false);
    expect(out).toBe("[render]\nfancy = false   # pretty\ndistance = 12\n");
    expect(applyField("toml", out, f[1], 16)).toBe("[render]\nfancy = false   # pretty\ndistance = 16\n");
  });

  it("escapes TOML strings", () => {
    const text = 'title = "a"\n';
    expect(applyField("toml", text, fields("toml", text)![0], 'say "hi"')).toBe('title = "say \\"hi\\""\n');
  });

  it("edits .properties in place and keeps CRLF", () => {
    const text = "# server\r\nmax=10\r\nmotd: Hello\r\n";
    const f = fields("properties", text)!;
    expect(f.map((x) => [x.key, x.value])).toEqual([["max", 10], ["motd", "Hello"]]);
    expect(applyField("properties", text, f[0], 20)).toBe("# server\r\nmax=20\r\nmotd: Hello\r\n");
  });

  it("walks nested JSON and keeps its indentation", () => {
    const text = '{\n    "enabled": true,\n    "hud": { "scale": 1.5, "mode": "compact" },\n    "list": [1]\n}\n';
    const f = fields("json", text)!;
    expect(f.map((x) => x.id)).toEqual(["enabled", "hud.scale", "hud.mode"]);
    const out = applyField("json", text, f[1], 2);
    expect(JSON.parse(out).hud.scale).toBe(2);
    expect(out).toContain('\n    "enabled": true');
    expect(out.endsWith("\n")).toBe(true);
  });

  it("knows which formats have a visual view", () => {
    expect(visualSupported("toml")).toBe(true);
    expect(visualSupported("json")).toBe(true);
    expect(visualSupported("yml")).toBe(false);
    expect(fields("json", "{ broken")).toBeNull();
  });
});
