// Promise wrapper around window.AndroidBridge.call(id, method, argsJson).
// Native resolves via window.__bridgeResolve(id, resultJson) or rejects via
// window.__bridgeReject(id, errorJson), and pushes events via
// window.__bridgeEvent(name, payloadJson).

export type BridgeErrorCode =
  | "CANCELLED"
  | "CONFLICT"
  | "DATA_LOSS"
  | "INVALID_SCENE"
  | "INVALID_FILE_TYPE"
  | "VERIFY_FAILED"
  | "PERMISSION_LOST"
  | "NOT_FOUND"
  | "UNAUTHORIZED_URI"
  | "IO_ERROR"
  | "TIMEOUT"
  | "UNKNOWN";

export interface BridgeErrorPayload {
  code: BridgeErrorCode;
  message: string;
  details?: Record<string, unknown>;
}

export class BridgeError extends Error {
  readonly code: BridgeErrorCode;
  readonly details?: Record<string, unknown>;

  constructor(code: BridgeErrorCode, message: string, details?: Record<string, unknown>) {
    super(message);
    this.name = "BridgeError";
    this.code = code;
    this.details = details;
  }
}

interface NativeBridgeInterface {
  call(id: string, method: string, argsJson: string): void;
}

type EventListener = (payload: unknown) => void;

interface PendingCall {
  resolve: (value: unknown) => void;
  reject: (err: BridgeError) => void;
  timer?: number;
}

declare global {
  interface Window {
    AndroidBridge?: NativeBridgeInterface;
    __bridgeResolve?: (id: string, resultJson: string) => void;
    __bridgeReject?: (id: string, errorJson: string) => void;
    __bridgeEvent?: (name: string, payloadJson: string) => void;
  }
}

const pending = new Map<string, PendingCall>();
const listeners = new Map<string, Set<EventListener>>();
let nextId = 1;

function ensureInstalled() {
  if (typeof window === "undefined") return;

  window.__bridgeResolve = (id: string, resultJson: string) => {
    const entry = pending.get(id);
    if (!entry) return;
    pending.delete(id);
    if (entry.timer !== undefined) window.clearTimeout(entry.timer);
    try {
      const parsed = resultJson ? JSON.parse(resultJson) : null;
      entry.resolve(parsed);
    } catch (e) {
      entry.reject(new BridgeError("UNKNOWN", `Invalid bridge JSON: ${String(e)}`));
    }
  };

  window.__bridgeReject = (id: string, errorJson: string) => {
    const entry = pending.get(id);
    if (!entry) return;
    pending.delete(id);
    if (entry.timer !== undefined) window.clearTimeout(entry.timer);
    try {
      const err = JSON.parse(errorJson) as Partial<BridgeErrorPayload>;
      entry.reject(
        new BridgeError(
          (err.code as BridgeErrorCode) ?? "UNKNOWN",
          err.message ?? "Native error",
          err.details,
        ),
      );
    } catch {
      entry.reject(new BridgeError("UNKNOWN", errorJson || "Native error"));
    }
  };

  window.__bridgeEvent = (name: string, payloadJson: string) => {
    const subs = listeners.get(name);
    if (!subs || subs.size === 0) return;
    let payload: unknown = null;
    if (payloadJson) {
      try {
        payload = JSON.parse(payloadJson);
      } catch {
        payload = payloadJson;
      }
    }
    for (const fn of subs) {
      fn(payload);
    }
  };
}

ensureInstalled();

export function hasAndroidBridge(): boolean {
  return typeof window !== "undefined" && typeof window.AndroidBridge?.call === "function";
}

export interface CallOptions {
  /** Timeout in ms. Omit (or 0) for interactive pickers that wait on the user. */
  timeoutMs?: number;
}

export function bridgeCall<T>(
  method: string,
  args: Record<string, unknown> = {},
  options: CallOptions = {},
): Promise<T> {
  ensureInstalled();
  if (!hasAndroidBridge()) {
    return Promise.reject(new BridgeError("UNKNOWN", "AndroidBridge is not available"));
  }
  const id = String(nextId++);
  return new Promise<T>((resolve, reject) => {
    let timer: number | undefined;
    if (options.timeoutMs && options.timeoutMs > 0) {
      timer = window.setTimeout(() => {
        if (!pending.has(id)) return;
        pending.delete(id);
        reject(new BridgeError("TIMEOUT", `Bridge call "${method}" timed out`));
      }, options.timeoutMs);
    }
    pending.set(id, {
      resolve: resolve as (value: unknown) => void,
      reject,
      timer,
    });
    try {
      window.AndroidBridge!.call(id, method, JSON.stringify(args));
    } catch (e) {
      pending.delete(id);
      if (timer !== undefined) window.clearTimeout(timer);
      reject(new BridgeError("UNKNOWN", `Bridge invocation failed: ${String(e)}`));
    }
  });
}

export function onBridgeEvent<T = unknown>(
  name: string,
  listener: (payload: T) => void,
): () => void {
  ensureInstalled();
  let set = listeners.get(name);
  if (!set) {
    set = new Set();
    listeners.set(name, set);
  }
  const wrapped = listener as EventListener;
  set.add(wrapped);
  return () => {
    set?.delete(wrapped);
  };
}

/**
 * If native returned a blobToken instead of inline `data` (for large scenes),
 * fetch the UTF-8 text from the local WebViewAssetLoader blob endpoint.
 */
export async function resolvePayloadData(result: {
  data?: string;
  blobToken?: string;
}): Promise<string> {
  if (typeof result.data === "string") return result.data;
  if (typeof result.blobToken === "string" && result.blobToken.length > 0) {
    const res = await fetch(`/__bridge_blob/${encodeURIComponent(result.blobToken)}`);
    if (!res.ok) {
      throw new BridgeError("IO_ERROR", `Failed to fetch file blob (${res.status})`);
    }
    return res.text();
  }
  throw new BridgeError("IO_ERROR", "Native response contained neither data nor blobToken");
}
