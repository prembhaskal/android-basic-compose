export interface OpenedFile {
  uri: string;
  name: string;
  data: string;
  lastModified: number;
  hash: string;
}

export interface CreatedFile {
  uri: string;
  name: string;
  hash: string;
}

export interface RecentFile {
  uri: string;
  name: string;
  lastOpened: number;
  available: boolean;
}

export type ThemePreference = "system" | "light" | "dark";

export interface AppPrefs {
  theme: ThemePreference;
  autosave: boolean;
  keepScreenOn: boolean;
}

export type WriteResult =
  | { status: "saved"; hash: string }
  | { status: "conflict"; currentHash: string | null }
  | { status: "needsConfirmation"; problems: string[] };

export interface IncomingIntent {
  uri: string;
  name?: string;
}

export interface FileStorage {
  readonly kind: "android" | "memory";

  /** Launch SAF file picker to open a .excalidraw / .json file. Returns null if cancelled. */
  open(): Promise<OpenedFile | null>;

  /** Launch SAF create picker and write `data`. Returns null if cancelled. */
  saveAs(suggestedName: string, data: string): Promise<CreatedFile | null>;

  /** Read an existing URI (e.g. from recents or incoming intent). */
  read(uri: string): Promise<OpenedFile>;

  /** Compute current SHA-256 of URI without loading the full payload. Returns null if unavailable. */
  fingerprint(uri: string): Promise<string | null>;

  /**
   * Safe-write `data` back to `uri`: validates scene, checks conflict against
   * `expectedBaseHash`, checks data-loss unless `allowDataLoss`, backs up, writes,
   * and verifies read-back.
   */
  write(params: {
    uri: string;
    data: string;
    expectedBaseHash?: string | null;
    force?: boolean;
    allowDataLoss?: boolean;
  }): Promise<WriteResult>;

  listRecents(): Promise<RecentFile[]>;
  removeRecent(uri: string): Promise<void>;

  exportFile(params: {
    suggestedName: string;
    mimeType: string;
    data: string;
    isBase64: boolean;
  }): Promise<boolean>;

  shareFile(params: {
    fileName: string;
    mimeType: string;
    data: string;
    isBase64: boolean;
  }): Promise<void>;

  loadLibrary(): Promise<string | null>;
  saveLibrary(content: string): Promise<void>;
  importLibraryFile(): Promise<{ name: string; content: string } | null>;
  openExternal(url: string): Promise<void>;

  getPrefs(): Promise<AppPrefs>;
  setPref<K extends keyof AppPrefs>(key: K, value: AppPrefs[K]): Promise<void>;

  getIncomingIntent(): Promise<IncomingIntent | null>;
  confirmExit(): Promise<void>;

  onIncomingIntent(listener: (intent: IncomingIntent) => void): () => void;
  onResumed(listener: () => void): () => void;
  onBackPressed(listener: () => void): () => void;
}
