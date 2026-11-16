import { describe, expect, it } from "vitest";
import { frontParts } from "./skinFront";

describe("skin front view", () => {
  it("modern wide skins use both limbs and every overlay", () => {
    const parts = frontParts(false, false);
    expect(parts).toHaveLength(12);
    expect(parts.some((p) => p.mirror)).toBe(false);
    // the figure is 16 wide and 32 tall
    for (const p of parts) {
      expect(p.dx).toBeGreaterThanOrEqual(0);
      expect(p.dx + p.w).toBeLessThanOrEqual(16);
      expect(p.dy + p.h).toBeLessThanOrEqual(32);
    }
  });

  it("slim arms are 3 pixels wide and touch the body", () => {
    const rightArm = frontParts(true, false).find((p) => p.sx === 44 && p.sy === 20)!;
    expect(rightArm.w).toBe(3);
    expect(rightArm.dx + rightArm.w).toBe(4);
  });

  it("legacy 64x32 skins mirror the right limbs and only have the hat overlay", () => {
    const parts = frontParts(false, true);
    expect(parts.filter((p) => p.mirror)).toHaveLength(2);
    expect(parts.every((p) => p.sy + p.h <= 32)).toBe(true);
  });
});
