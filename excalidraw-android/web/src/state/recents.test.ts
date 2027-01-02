import { describe, expect, it } from "vitest";
import { MAX_RECENTS, decideResumeAction, upsertRecent } from "./recents";
import type { RecentFile } from "../storage/FileStorage";

function makeRecent(i: number): RecentFile {
  return {
    uri: `content://doc/${i}`,
    name: `doc-${i}.excalidraw`,
    lastOpened: i * 1000,
    available: true,
  };
}

describe("recents eviction", () => {
  it("moves reopened entries to the top without duplicating", () => {
    let list: RecentFile[] = [];
    list = upsertRecent(list, makeRecent(1));
    list = upsertRecent(list, makeRecent(2));
    list = upsertRecent(list, { ...makeRecent(1), lastOpened: 9999 });
    expect(list.map((r) => r.uri)).toEqual(["content://doc/1", "content://doc/2"]);
    expect(list[0].lastOpened).toBe(9999);
  });

  it("evicts oldest entries past MAX_RECENTS (20)", () => {
    let list: RecentFile[] = [];
    for (let i = 1; i <= 25; i++) {
      list = upsertRecent(list, makeRecent(i));
    }
    expect(list).toHaveLength(MAX_RECENTS);
    expect(list[0].uri).toBe("content://doc/25");
    expect(list[list.length - 1].uri).toBe("content://doc/6");
  });
});

describe("resume conflict decision", () => {
  it("noops when hash matches or file is untitled", () => {
    expect(decideResumeAction({ baseHash: null, diskHash: "a", isDirty: false })).toBe("noop");
    expect(decideResumeAction({ baseHash: "a", diskHash: "a", isDirty: false })).toBe("noop");
    expect(decideResumeAction({ baseHash: "a", diskHash: "a", isDirty: true })).toBe("noop");
  });

  it("reloads when disk changed and editor is clean", () => {
    expect(decideResumeAction({ baseHash: "a", diskHash: "b", isDirty: false })).toBe("reload");
  });

  it("flags conflict when disk changed and editor is dirty", () => {
    expect(decideResumeAction({ baseHash: "a", diskHash: "b", isDirty: true })).toBe(
      "flag-conflict",
    );
  });
});
