import type { RecentFile } from "../storage/FileStorage";

export const MAX_RECENTS = 20;

/**
 * Insert or move `entry` to the front of the recents list and evict entries beyond MAX_RECENTS.
 */
export function upsertRecent(
  recents: readonly RecentFile[],
  entry: RecentFile,
  max = MAX_RECENTS,
): RecentFile[] {
  const filtered = recents.filter((r) => r.uri !== entry.uri);
  return [entry, ...filtered].slice(0, max);
}

/** Decide how to handle a resume event when the on-disk hash is compared to baseHash. */
export type ResumeAction = "noop" | "reload" | "flag-conflict";

export function decideResumeAction(params: {
  baseHash: string | null;
  diskHash: string | null;
  isDirty: boolean;
}): ResumeAction {
  if (!params.baseHash || !params.diskHash) return "noop";
  if (params.diskHash === params.baseHash) return "noop";
  return params.isDirty ? "flag-conflict" : "reload";
}
