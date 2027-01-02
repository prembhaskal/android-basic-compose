import {
  BridgeError,
  bridgeCall,
  onBridgeEvent,
  resolvePayloadData,
} from "../bridge/bridge";
import type {
  AppPrefs,
  CreatedFile,
  FileStorage,
  IncomingIntent,
  OpenedFile,
  RecentFile,
  WriteResult,
} from "./FileStorage";

interface NativeFileResponse {
  uri: string;
  name: string;
  data?: string;
  blobToken?: string;
  lastModified: number;
  hash: string;
}

const IO_TIMEOUT_MS = 30_000;

export class AndroidStorage implements FileStorage {
  readonly kind = "android" as const;

  async open(): Promise<OpenedFile | null> {
    try {
      const res = await bridgeCall<NativeFileResponse>("pickOpen");
      const data = await resolvePayloadData(res);
      return {
        uri: res.uri,
        name: res.name,
        data,
        lastModified: res.lastModified,
        hash: res.hash,
      };
    } catch (e) {
      if (e instanceof BridgeError && e.code === "CANCELLED") return null;
      throw e;
    }
  }

  async saveAs(suggestedName: string, data: string): Promise<CreatedFile | null> {
    try {
      return await bridgeCall<CreatedFile>("pickCreate", { suggestedName, data });
    } catch (e) {
      if (e instanceof BridgeError && e.code === "CANCELLED") return null;
      throw e;
    }
  }

  async read(uri: string): Promise<OpenedFile> {
    const res = await bridgeCall<NativeFileResponse>("read", { uri }, { timeoutMs: IO_TIMEOUT_MS });
    const data = await resolvePayloadData(res);
    return {
      uri: res.uri,
      name: res.name,
      data,
      lastModified: res.lastModified,
      hash: res.hash,
    };
  }

  async fingerprint(uri: string): Promise<string | null> {
    const res = await bridgeCall<{ hash: string | null }>(
      "fingerprint",
      { uri },
      { timeoutMs: IO_TIMEOUT_MS },
    );
    return res.hash ?? null;
  }

  async write(params: {
    uri: string;
    data: string;
    expectedBaseHash?: string | null;
    force?: boolean;
    allowDataLoss?: boolean;
  }): Promise<WriteResult> {
    try {
      const res = await bridgeCall<{ hash: string }>(
        "write",
        {
          uri: params.uri,
          data: params.data,
          expectedBaseHash: params.expectedBaseHash ?? null,
          force: !!params.force,
          allowDataLoss: !!params.allowDataLoss,
        },
        { timeoutMs: IO_TIMEOUT_MS },
      );
      return { status: "saved", hash: res.hash };
    } catch (e) {
      if (e instanceof BridgeError && e.code === "CONFLICT") {
        const currentHash =
          typeof e.details?.currentHash === "string" ? e.details.currentHash : null;
        return { status: "conflict", currentHash };
      }
      if (e instanceof BridgeError && e.code === "DATA_LOSS") {
        const problems = Array.isArray(e.details?.problems)
          ? (e.details!.problems as string[])
          : [e.message];
        return { status: "needsConfirmation", problems };
      }
      throw e;
    }
  }

  async listRecents(): Promise<RecentFile[]> {
    const res = await bridgeCall<{ items: RecentFile[] }>(
      "listRecents",
      {},
      { timeoutMs: IO_TIMEOUT_MS },
    );
    return res.items ?? [];
  }

  async removeRecent(uri: string): Promise<void> {
    await bridgeCall("removeRecent", { uri }, { timeoutMs: IO_TIMEOUT_MS });
  }

  async exportFile(params: {
    suggestedName: string;
    mimeType: string;
    data: string;
    isBase64: boolean;
  }): Promise<boolean> {
    try {
      await bridgeCall("exportFile", params);
      return true;
    } catch (e) {
      if (e instanceof BridgeError && e.code === "CANCELLED") return false;
      throw e;
    }
  }

  async shareFile(params: {
    fileName: string;
    mimeType: string;
    data: string;
    isBase64: boolean;
  }): Promise<void> {
    await bridgeCall("shareFile", params, { timeoutMs: IO_TIMEOUT_MS });
  }

  async loadLibrary(): Promise<string | null> {
    const res = await bridgeCall<{ content: string | null }>(
      "loadLibrary",
      {},
      { timeoutMs: IO_TIMEOUT_MS },
    );
    return res.content ?? null;
  }

  async saveLibrary(content: string): Promise<void> {
    await bridgeCall("saveLibrary", { content }, { timeoutMs: IO_TIMEOUT_MS });
  }

  async importLibraryFile(): Promise<{ name: string; content: string } | null> {
    try {
      const res = await bridgeCall<{ name: string; data?: string; blobToken?: string }>(
        "pickLibrary",
      );
      const content = await resolvePayloadData(res);
      return { name: res.name, content };
    } catch (e) {
      if (e instanceof BridgeError && e.code === "CANCELLED") return null;
      throw e;
    }
  }

  async openExternal(url: string): Promise<void> {
    await bridgeCall("openExternal", { url }, { timeoutMs: 5_000 });
  }

  async getPrefs(): Promise<AppPrefs> {
    return bridgeCall<AppPrefs>("getPrefs", {}, { timeoutMs: IO_TIMEOUT_MS });
  }

  async setPref<K extends keyof AppPrefs>(key: K, value: AppPrefs[K]): Promise<void> {
    await bridgeCall("setPref", { key, value }, { timeoutMs: IO_TIMEOUT_MS });
  }

  async getIncomingIntent(): Promise<IncomingIntent | null> {
    const res = await bridgeCall<{ uri?: string | null; name?: string | null }>(
      "getIncomingIntent",
      {},
      { timeoutMs: IO_TIMEOUT_MS },
    );
    if (!res?.uri) return null;
    return { uri: res.uri, name: res.name ?? undefined };
  }

  async confirmExit(): Promise<void> {
    await bridgeCall("confirmExit", {}, { timeoutMs: 5_000 });
  }

  onIncomingIntent(listener: (intent: IncomingIntent) => void): () => void {
    return onBridgeEvent<IncomingIntent>("incomingIntent", (p) => {
      if (p?.uri) listener(p);
    });
  }

  onResumed(listener: () => void): () => void {
    return onBridgeEvent("resumed", () => listener());
  }

  onBackPressed(listener: () => void): () => void {
    return onBridgeEvent("backPressed", () => listener());
  }
}
