// @vitest-environment jsdom
import { describe, expect, it } from "vitest";
import { MemoryStorage } from "./memoryStorage";

const sceneWithRect = (id: string) =>
  JSON.stringify({
    type: "excalidraw",
    version: 2,
    elements: [{ id, type: "rectangle", isDeleted: false }],
    appState: {},
    files: {},
  });

const emptyScene = JSON.stringify({
  type: "excalidraw",
  version: 2,
  elements: [],
  appState: {},
  files: {},
});

describe("MemoryStorage safe-save rules", () => {
  it("detects conflict when file changes externally and allows force overwrite", async () => {
    const store = new MemoryStorage(false);
    const created = await store.saveAs("test.excalidraw", sceneWithRect("r1"));
    expect(created).not.toBeNull();

    store.setExternalContent(created!.uri, sceneWithRect("remote"));

    const conflict = await store.write({
      uri: created!.uri,
      data: sceneWithRect("local"),
      expectedBaseHash: created!.hash,
    });
    expect(conflict.status).toBe("conflict");

    const forced = await store.write({
      uri: created!.uri,
      data: sceneWithRect("local"),
      expectedBaseHash: created!.hash,
      force: true,
    });
    expect(forced.status).toBe("saved");
    expect(store.getBackups(created!.uri)).toHaveLength(1);
  });

  it("blocks emptying a non-empty diagram unless allowDataLoss is true", async () => {
    const store = new MemoryStorage(false);
    const created = await store.saveAs("test.excalidraw", sceneWithRect("r1"));

    const res = await store.write({
      uri: created!.uri,
      data: emptyScene,
      expectedBaseHash: created!.hash,
    });
    expect(res.status).toBe("needsConfirmation");

    const allowed = await store.write({
      uri: created!.uri,
      data: emptyScene,
      expectedBaseHash: created!.hash,
      allowDataLoss: true,
    });
    expect(allowed.status).toBe("saved");
  });

  it("retains at most 20 backups per file", async () => {
    const store = new MemoryStorage(false);
    const created = await store.saveAs("test.excalidraw", sceneWithRect("r0"));
    let hash = created!.hash;

    for (let i = 1; i <= 25; i++) {
      const r = await store.write({
        uri: created!.uri,
        data: sceneWithRect(`r${i}`),
        expectedBaseHash: hash,
      });
      expect(r.status).toBe("saved");
      if (r.status === "saved") hash = r.hash;
    }

    expect(store.getBackups(created!.uri)).toHaveLength(20);
  });
});
