import { hasAndroidBridge } from "../bridge/bridge";
import { AndroidStorage } from "./androidStorage";
import type { FileStorage } from "./FileStorage";
import { MemoryStorage } from "./memoryStorage";

export * from "./FileStorage";
export { AndroidStorage } from "./androidStorage";
export { MemoryStorage } from "./memoryStorage";

export function createStorage(): FileStorage {
  return hasAndroidBridge() ? new AndroidStorage() : new MemoryStorage(true, true);
}
