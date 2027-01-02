// @vitest-environment jsdom
import { describe, expect, it } from "vitest";
import type { AppState, BinaryFiles } from "@excalidraw/excalidraw/types";
import {
  EMPTY_SCENE,
  displayTitle,
  findDataLossProblems,
  isAcceptedDiagramName,
  parseScene,
  serializeScene,
  sha256Hex,
  suggestedFileName,
  validateSceneJson,
} from "./scene";

const PNG_1PX =
  "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";

const baseEl = {
  angle: 0,
  strokeColor: "#1e1e1e",
  backgroundColor: "transparent",
  fillStyle: "solid",
  strokeWidth: 2,
  strokeStyle: "solid",
  roughness: 1,
  opacity: 100,
  groupIds: [],
  frameId: null,
  roundness: null,
  seed: 1,
  version: 3,
  versionNonce: 7,
  isDeleted: false,
  boundElements: null,
  updated: 1,
  link: null,
  locked: false,
};

const sampleScene = {
  type: "excalidraw",
  version: 2,
  source: "test",
  elements: [
    {
      ...baseEl,
      id: "rect1",
      type: "rectangle",
      x: 0,
      y: 0,
      width: 100,
      height: 50,
      index: "a0",
      customData: { docRef: "keep-me" },
    },
    {
      ...baseEl,
      id: "img1",
      type: "image",
      x: 200,
      y: 0,
      width: 10,
      height: 10,
      index: "a1",
      fileId: "file-abc",
      status: "saved",
      scale: [1, 1],
      crop: null,
    },
    {
      ...baseEl,
      id: "gone",
      type: "ellipse",
      x: 0,
      y: 0,
      width: 5,
      height: 5,
      index: "a2",
      isDeleted: true,
    },
  ],
  appState: { viewBackgroundColor: "#fafafa", gridSize: 20 },
  files: {
    "file-abc": { id: "file-abc", mimeType: "image/png", dataURL: PNG_1PX, created: 1 },
    orphan: { id: "orphan", mimeType: "image/png", dataURL: PNG_1PX, created: 1 },
  },
};

describe("scene validation & round-trip", () => {
  it("preserves elements, customData, and referenced embedded images", () => {
    const data = parseScene(JSON.stringify(sampleScene));
    const live = (data.elements ?? []).filter((e) => !e.isDeleted);
    const out = JSON.parse(
      serializeScene(live, data.appState as AppState, data.files as BinaryFiles),
    );

    expect(out.type).toBe("excalidraw");
    expect(out.elements.map((e: { id: string }) => e.id)).toEqual(["rect1", "img1"]);
    expect(out.elements[0].customData).toEqual({ docRef: "keep-me" });
    expect(out.elements[1].fileId).toBe("file-abc");
    expect(out.files["file-abc"].dataURL).toBe(PNG_1PX);
    expect(out.files.orphan).toBeUndefined();
    expect(out.appState.viewBackgroundColor).toBe("#fafafa");
  });

  it("rejects non-scenes", () => {
    expect(() => parseScene("not json")).toThrow(/JSON/);
    expect(() => parseScene(JSON.stringify({ type: "excalidrawlib", elements: [] }))).toThrow(
      /scene/,
    );
    expect(() => parseScene(JSON.stringify({ type: "excalidraw" }))).toThrow(/scene/);
    expect(() => parseScene(EMPTY_SCENE)).not.toThrow();
  });
});

describe("data-loss detection", () => {
  it("flags emptying a non-empty diagram", () => {
    const oldS = validateSceneJson(JSON.stringify(sampleScene));
    const emptyS = validateSceneJson(
      JSON.stringify({
        type: "excalidraw",
        elements: [{ id: "gone", type: "rectangle", isDeleted: true }],
      }),
    );
    const problems = findDataLossProblems(oldS, emptyS);
    expect(problems).toHaveLength(1);
    expect(problems[0]).toContain("emptied");
  });

  it("flags missing image data for surviving image elements", () => {
    const oldS = validateSceneJson(JSON.stringify(sampleScene));
    const droppedImg = validateSceneJson(
      JSON.stringify({
        type: "excalidraw",
        elements: [sampleScene.elements[0], sampleScene.elements[1]],
        files: {},
      }),
    );
    const problems = findDataLossProblems(oldS, droppedImg);
    expect(problems).toHaveLength(1);
    expect(problems[0]).toContain("embedded image");
  });

  it("allows removing an image element intentionally", () => {
    const oldS = validateSceneJson(JSON.stringify(sampleScene));
    const removedImg = validateSceneJson(
      JSON.stringify({
        type: "excalidraw",
        elements: [sampleScene.elements[0]],
        files: {},
      }),
    );
    expect(findDataLossProblems(oldS, removedImg)).toEqual([]);
  });
});

describe("hashing & filename helpers", () => {
  it("computes standard SHA-256 hex", async () => {
    expect(await sha256Hex("abc")).toBe(
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
    );
  });

  it("filters accepted diagram extensions", () => {
    expect(isAcceptedDiagramName("arch.excalidraw")).toBe(true);
    expect(isAcceptedDiagramName("arch.EXCALIDRAW")).toBe(true);
    expect(isAcceptedDiagramName("arch.json")).toBe(true);
    expect(isAcceptedDiagramName("notes.txt")).toBe(false);
  });

  it("formats displayTitle and suggestedFileName", () => {
    expect(displayTitle("system.excalidraw")).toBe("system");
    expect(displayTitle("system.json")).toBe("system");
    expect(displayTitle(null)).toBe("Untitled");
    expect(suggestedFileName("system.excalidraw", ".png")).toBe("system.png");
    expect(suggestedFileName(null, ".excalidraw")).toBe("Untitled.excalidraw");
  });
});
