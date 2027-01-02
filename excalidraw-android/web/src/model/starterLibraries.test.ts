// @vitest-environment jsdom
import { describe, expect, it } from "vitest";
import { restoreLibraryItems } from "@excalidraw/excalidraw";
import { STARTER_PACKS, parseLibraryFile } from "./starterLibraries";

describe("starter library packs", () => {
  it("all starter packs restore cleanly with Excalidraw", () => {
    expect(STARTER_PACKS.length).toBeGreaterThanOrEqual(2);
    for (const pack of STARTER_PACKS) {
      expect(pack.items.length).toBeGreaterThan(0);
      const restored = restoreLibraryItems(pack.items, "published");
      expect(restored).toHaveLength(pack.items.length);
      for (const item of restored) {
        expect(item.elements.length).toBeGreaterThan(0);
      }
    }
  });

  it("parseLibraryFile handles v2 .excalidrawlib and rejects invalid input", () => {
    const valid = JSON.stringify({
      type: "excalidrawlib",
      version: 2,
      libraryItems: STARTER_PACKS[0].items,
    });
    const parsed = parseLibraryFile(valid);
    expect(parsed).toHaveLength(STARTER_PACKS[0].items.length);

    expect(() => parseLibraryFile("not json")).toThrow(/JSON/);
    expect(() => parseLibraryFile(JSON.stringify({ type: "excalidrawlib", libraryItems: [] }))).toThrow(
      /no items/,
    );
  });
});
