// @vitest-environment jsdom
import { afterEach, describe, expect, it } from "vitest";
import { BridgeError, bridgeCall, onBridgeEvent } from "./bridge";

describe("bridge promise wrapper", () => {
  afterEach(() => {
    delete window.AndroidBridge;
  });

  it("resolves calls via __bridgeResolve", async () => {
    window.AndroidBridge = {
      call(id, method, argsJson) {
        expect(method).toBe("read");
        expect(JSON.parse(argsJson)).toEqual({ uri: "content://1" });
        window.__bridgeResolve!(id, JSON.stringify({ data: "ok" }));
      },
    };
    const res = await bridgeCall<{ data: string }>("read", { uri: "content://1" });
    expect(res).toEqual({ data: "ok" });
  });

  it("rejects calls with typed BridgeError via __bridgeReject", async () => {
    window.AndroidBridge = {
      call(id) {
        window.__bridgeReject!(
          id,
          JSON.stringify({ code: "CONFLICT", message: "Changed", details: { currentHash: "abc" } }),
        );
      },
    };
    await expect(bridgeCall("write", {})).rejects.toMatchObject({
      name: "BridgeError",
      code: "CONFLICT",
      details: { currentHash: "abc" },
    } satisfies Partial<BridgeError>);
  });

  it("dispatches native events to listeners", () => {
    const received: unknown[] = [];
    const unsub = onBridgeEvent("resumed", (p) => received.push(p));
    window.__bridgeEvent!("resumed", JSON.stringify({ ts: 123 }));
    unsub();
    window.__bridgeEvent!("resumed", JSON.stringify({ ts: 456 }));
    expect(received).toEqual([{ ts: 123 }]);
  });
});
