import { BridgeError } from "../bridge/bridge";
import {
  EMPTY_SCENE,
  findDataLossProblems,
  sha256Hex,
  validateSceneJson,
} from "../model/scene";
import { upsertRecent } from "../state/recents";
import type {
  AppPrefs,
  CreatedFile,
  FileStorage,
  IncomingIntent,
  OpenedFile,
  RecentFile,
  WriteResult,
} from "./FileStorage";

interface MemoryEntry {
  uri: string;
  name: string;
  data: string;
  lastModified: number;
  backups: string[];
}

/**
 * In-memory FileStorage implementation for `vite dev` in a desktop browser and for unit tests.
 */
export class MemoryStorage implements FileStorage {
  readonly kind = "memory" as const;

  private files = new Map<string, MemoryEntry>();
  private recents: RecentFile[] = [];
  private library: string | null = null;
  private prefs: AppPrefs = {
    theme: "system",
    autosave: false,
    keepScreenOn: false,
  };
  private nextId = 1;
  private maxBackups = 20;
  private interactive: boolean;

  constructor(seedSample = true, interactive = false) {
    this.interactive = interactive;
    if (seedSample) {
      const uri = "memory://sample/welcome.excalidraw";
      this.files.set(uri, {
        uri,
        name: "welcome.excalidraw",
        data: EMPTY_SCENE,
        lastModified: Date.now(),
        backups: [],
      });
      this.recents = upsertRecent(this.recents, {
        uri,
        name: "welcome.excalidraw",
        lastOpened: Date.now(),
        available: true,
      });
    }
  }

  /** Test helper: mutate file contents externally to simulate Drive sync conflict. */
  setExternalContent(uri: string, data: string): void {
    const existing = this.files.get(uri);
    if (!existing) throw new Error(`Unknown uri: ${uri}`);
    existing.data = data;
    existing.lastModified = Date.now();
  }

  /** Test helper: delete file externally. */
  deleteExternal(uri: string): void {
    this.files.delete(uri);
  }

  /** Test helper: inspect backups retained for a URI. */
  getBackups(uri: string): string[] {
    return [...(this.files.get(uri)?.backups ?? [])];
  }

  async open(): Promise<OpenedFile | null> {
    if (typeof document !== "undefined") {
      return this.openFromBrowserInput();
    }
    const first = this.files.values().next().value as MemoryEntry | undefined;
    if (!first) return null;
    return this.read(first.uri);
  }

  private openFromBrowserInput(): Promise<OpenedFile | null> {
    return new Promise((resolve, reject) => {
      const input = document.createElement("input");
      input.type = "file";
      input.accept = ".excalidraw,.json,application/json";
      input.onchange = async () => {
        const file = input.files?.[0];
        if (!file) return resolve(null);
        try {
          const data = await file.text();
          validateSceneJson(data);
          const uri = `memory://browser/${this.nextId++}/${encodeURIComponent(file.name)}`;
          const hash = await sha256Hex(data);
          const entry: MemoryEntry = {
            uri,
            name: file.name,
            data,
            lastModified: file.lastModified || Date.now(),
            backups: [],
          };
          this.files.set(uri, entry);
          this.noteRecent(uri, file.name);
          resolve({
            uri,
            name: file.name,
            data,
            lastModified: entry.lastModified,
            hash,
          });
        } catch (e) {
          reject(e);
        }
      };
      input.click();
    });
  }

  async saveAs(suggestedName: string, data: string): Promise<CreatedFile | null> {
    validateSceneJson(data);
    const name =
      this.interactive && typeof window !== "undefined" && typeof window.prompt === "function"
        ? window.prompt("Save diagram as:", suggestedName)
        : suggestedName;
    if (!name || !name.trim()) return null;
    const clean = name.trim().endsWith(".excalidraw") ? name.trim() : `${name.trim()}.excalidraw`;
    const uri = `memory://doc/${this.nextId++}/${encodeURIComponent(clean)}`;
    const hash = await sha256Hex(data);
    this.files.set(uri, {
      uri,
      name: clean,
      data,
      lastModified: Date.now(),
      backups: [],
    });
    this.noteRecent(uri, clean);
    return { uri, name: clean, hash };
  }

  async read(uri: string): Promise<OpenedFile> {
    const entry = this.files.get(uri);
    if (!entry) {
      throw new BridgeError("NOT_FOUND", `File not found: ${uri}`);
    }
    const hash = await sha256Hex(entry.data);
    this.noteRecent(uri, entry.name);
    return {
      uri: entry.uri,
      name: entry.name,
      data: entry.data,
      lastModified: entry.lastModified,
      hash,
    };
  }

  async fingerprint(uri: string): Promise<string | null> {
    const entry = this.files.get(uri);
    if (!entry) return null;
    return sha256Hex(entry.data);
  }

  async write(params: {
    uri: string;
    data: string;
    expectedBaseHash?: string | null;
    force?: boolean;
    allowDataLoss?: boolean;
  }): Promise<WriteResult> {
    let newScene;
    try {
      newScene = validateSceneJson(params.data);
    } catch (e) {
      throw new BridgeError("INVALID_SCENE", e instanceof Error ? e.message : "Not a scene");
    }

    const entry = this.files.get(params.uri);
    if (!entry) {
      if (params.expectedBaseHash && !params.force) {
        return { status: "conflict", currentHash: null };
      }
      throw new BridgeError("NOT_FOUND", `File not found: ${params.uri}`);
    }

    const currentHash = await sha256Hex(entry.data);
    if (params.expectedBaseHash && currentHash !== params.expectedBaseHash && !params.force) {
      return { status: "conflict", currentHash };
    }

    if (!params.allowDataLoss) {
      try {
        const oldScene = validateSceneJson(entry.data);
        const problems = findDataLossProblems(oldScene, newScene);
        if (problems.length > 0) {
          return { status: "needsConfirmation", problems };
        }
      } catch {
        // Existing file wasn't a valid scene; skip data-loss diff.
      }
    }

    if (entry.data === params.data) {
      return { status: "saved", hash: currentHash };
    }

    entry.backups.push(entry.data);
    if (entry.backups.length > this.maxBackups) {
      entry.backups.splice(0, entry.backups.length - this.maxBackups);
    }
    entry.data = params.data;
    entry.lastModified = Date.now();
    this.noteRecent(entry.uri, entry.name);
    const newHash = await sha256Hex(params.data);
    return { status: "saved", hash: newHash };
  }

  async listRecents(): Promise<RecentFile[]> {
    return this.recents.map((r) => ({
      ...r,
      available: this.files.has(r.uri),
    }));
  }

  async removeRecent(uri: string): Promise<void> {
    this.recents = this.recents.filter((r) => r.uri !== uri);
  }

  async exportFile(params: {
    suggestedName: string;
    mimeType: string;
    data: string;
    isBase64: boolean;
  }): Promise<boolean> {
    if (typeof document === "undefined") return true;
    const blob = params.isBase64
      ? new Blob([Uint8Array.from(atob(params.data), (c) => c.charCodeAt(0))], {
          type: params.mimeType,
        })
      : new Blob([params.data], { type: params.mimeType });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = params.suggestedName;
    a.click();
    URL.revokeObjectURL(url);
    return true;
  }

  async shareFile(params: {
    fileName: string;
    mimeType: string;
    data: string;
    isBase64: boolean;
  }): Promise<void> {
    await this.exportFile({
      suggestedName: params.fileName,
      mimeType: params.mimeType,
      data: params.data,
      isBase64: params.isBase64,
    });
  }

  async loadLibrary(): Promise<string | null> {
    return this.library;
  }

  async saveLibrary(content: string): Promise<void> {
    this.library = content;
  }

  async importLibraryFile(): Promise<{ name: string; content: string } | null> {
    if (typeof document === "undefined") return null;
    return new Promise((resolve) => {
      const input = document.createElement("input");
      input.type = "file";
      input.accept = ".excalidrawlib,.json,application/json";
      input.onchange = async () => {
        const file = input.files?.[0];
        if (!file) return resolve(null);
        resolve({ name: file.name, content: await file.text() });
      };
      input.click();
    });
  }

  async openExternal(url: string): Promise<void> {
    if (typeof window !== "undefined") {
      window.open(url, "_blank", "noopener,noreferrer");
    }
  }

  async getPrefs(): Promise<AppPrefs> {
    return { ...this.prefs };
  }

  async setPref<K extends keyof AppPrefs>(key: K, value: AppPrefs[K]): Promise<void> {
    this.prefs = { ...this.prefs, [key]: value };
  }

  async getIncomingIntent(): Promise<IncomingIntent | null> {
    return null;
  }

  async confirmExit(): Promise<void> {
    // No-op in browser.
  }

  onIncomingIntent(): () => void {
    return () => {};
  }

  onResumed(): () => void {
    return () => {};
  }

  onBackPressed(): () => void {
    return () => {};
  }

  private noteRecent(uri: string, name: string): void {
    this.recents = upsertRecent(this.recents, {
      uri,
      name,
      lastOpened: Date.now(),
      available: true,
    });
  }
}
