import {
  exportToBlob,
  exportToSvg,
  hashElementsVersion,
  restore,
  serializeAsJSON,
} from "@excalidraw/excalidraw";
import type { ExcalidrawElement } from "@excalidraw/excalidraw/element/types";
import type {
  AppState,
  BinaryFiles,
  ExcalidrawInitialDataState,
} from "@excalidraw/excalidraw/types";

export const EMPTY_SCENE = JSON.stringify({
  type: "excalidraw",
  version: 2,
  source: "excalidroid",
  elements: [],
  appState: { viewBackgroundColor: "#ffffff" },
  files: {},
});

export interface RawScene {
  type: "excalidraw";
  elements: Record<string, unknown>[];
  files?: Record<string, { dataURL?: unknown } | undefined>;
  [key: string]: unknown;
}

/** Validate raw JSON text as an Excalidraw scene without invoking Excalidraw's restore(). */
export function validateSceneJson(text: string): RawScene {
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    throw new Error("File is not valid JSON");
  }
  const d = data as { type?: unknown; elements?: unknown };
  if (!d || typeof d !== "object" || d.type !== "excalidraw" || !Array.isArray(d.elements)) {
    throw new Error("File is not an Excalidraw scene");
  }
  return d as RawScene;
}

/** Parse .excalidraw text into Excalidraw initial data. Throws on anything that isn't a scene. */
export function parseScene(text: string): ExcalidrawInitialDataState {
  const raw = validateSceneJson(text);
  const restored = restore(raw as never, null, null, { repairBindings: true });
  return { ...restored, scrollToContent: true };
}

export function serializeScene(
  elements: readonly ExcalidrawElement[],
  appState: AppState,
  files: BinaryFiles,
): string {
  return serializeAsJSON(elements, appState, files, "local");
}

/** Cheap fingerprint of user-visible content, used for the unsaved-changes indicator. */
export function contentSignature(
  elements: readonly ExcalidrawElement[],
  appState: Pick<AppState, "viewBackgroundColor">,
): string {
  return `${hashElementsVersion(elements)}|${elements.length}|${appState.viewBackgroundColor}`;
}

/** SHA-256 hex digest of UTF-8 text. */
export async function sha256Hex(text: string): Promise<string> {
  const bytes = new TextEncoder().encode(text);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function liveElements(scene: RawScene): Record<string, unknown>[] {
  return scene.elements.filter(
    (e) => e && typeof e === "object" && (e as { isDeleted?: unknown }).isDeleted !== true,
  );
}

function hasFileData(entry: unknown): boolean {
  if (!entry || typeof entry !== "object") return false;
  const url = (entry as { dataURL?: unknown }).dataURL;
  return typeof url === "string" && url.length > 0;
}

/**
 * Detect destructive saves that the user probably didn't intend:
 * - emptying a non-empty diagram
 * - dropping image data (`files`) for image elements still present in the scene
 */
export function findDataLossProblems(oldScene: RawScene, newScene: RawScene): string[] {
  const problems: string[] = [];
  const oldLive = liveElements(oldScene);
  const newLive = liveElements(newScene);

  if (newLive.length === 0 && oldLive.length > 0) {
    problems.push(
      `The diagram would be emptied (the file on disk has ${oldLive.length} elements).`,
    );
  }

  const oldFiles = oldScene.files ?? {};
  const newFiles = newScene.files ?? {};
  let lostImages = 0;
  for (const el of newLive) {
    if (el.type !== "image") continue;
    const fileId = el.fileId;
    if (typeof fileId !== "string") continue;
    if (!hasFileData(newFiles[fileId]) && hasFileData(oldFiles[fileId])) {
      lostImages++;
    }
  }
  if (lostImages > 0) {
    problems.push(`${lostImages} embedded image(s) would lose their image data.`);
  }
  return problems;
}

/** Check if a picked filename is an accepted Excalidraw diagram extension. */
export function isAcceptedDiagramName(name: string): boolean {
  const lower = name.trim().toLowerCase();
  return lower.endsWith(".excalidraw") || lower.endsWith(".json");
}

/** Display title without the .excalidraw / .json extension. */
export function displayTitle(name: string | null | undefined): string {
  if (!name) return "Untitled";
  return name.replace(/\.(excalidraw|json)$/i, "") || "Untitled";
}

/** Suggest a safe filename with the requested extension. */
export function suggestedFileName(baseName: string | null | undefined, ext: string): string {
  const clean = displayTitle(baseName)
    .replace(/[/\\:*?"<>|]/g, "_")
    .trim();
  const stem = clean || "Untitled";
  return stem.toLowerCase().endsWith(ext.toLowerCase()) ? stem : `${stem}${ext}`;
}

/** Export 2x PNG with embedded scene, returned as base64 (without data URL prefix). */
export async function exportPngBase64(
  elements: readonly ExcalidrawElement[],
  appState: AppState,
  files: BinaryFiles,
): Promise<string> {
  const blob = await exportToBlob({
    elements: elements.filter((e) => !e.isDeleted),
    appState: {
      ...appState,
      exportEmbedScene: true,
      exportBackground: true,
      exportWithDarkMode: appState.theme === "dark",
    },
    files,
    mimeType: "image/png",
    exportPadding: 16,
    getDimensions: (width: number, height: number) => ({
      width: width * 2,
      height: height * 2,
      scale: 2,
    }),
  });
  const bytes = new Uint8Array(await blob.arrayBuffer());
  let binary = "";
  for (let i = 0; i < bytes.length; i += 0x8000) {
    binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  }
  return btoa(binary);
}

/** Export SVG string with embedded scene. */
export async function exportSvgString(
  elements: readonly ExcalidrawElement[],
  appState: AppState,
  files: BinaryFiles,
): Promise<string> {
  const svg = await exportToSvg({
    elements: elements.filter((e) => !e.isDeleted),
    appState: {
      ...appState,
      exportEmbedScene: true,
      exportBackground: true,
      exportWithDarkMode: appState.theme === "dark",
    },
    files,
    exportPadding: 16,
  });
  return new XMLSerializer().serializeToString(svg);
}
