import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  Excalidraw,
  MainMenu,
  restoreLibraryItems,
  serializeLibraryAsJSON,
} from "@excalidraw/excalidraw";
import type { OrderedExcalidrawElement } from "@excalidraw/excalidraw/element/types";
import type {
  AppState,
  BinaryFiles,
  ExcalidrawImperativeAPI,
  ExcalidrawInitialDataState,
  LibraryItems,
} from "@excalidraw/excalidraw/types";
import "@excalidraw/excalidraw/index.css";

import { BridgeError } from "../bridge/bridge";
import {
  EMPTY_SCENE,
  contentSignature,
  displayTitle,
  exportPngBase64,
  exportSvgString,
  parseScene,
  serializeScene,
  suggestedFileName,
} from "../model/scene";
import {
  STARTER_PACKS,
  parseLibraryFile,
  type StarterPack,
} from "../model/starterLibraries";
import { decideResumeAction } from "../state/recents";
import {
  createStorage,
  type AppPrefs,
  type FileStorage,
  type RecentFile,
  type ThemePreference,
} from "../storage";
import { useDialog } from "./Dialog";
import { LibrariesSheet } from "./LibrariesSheet";
import { RecentsSheet } from "./RecentsSheet";
import { TopBar } from "./TopBar";

interface CurrentFile {
  uri: string | null;
  name: string | null;
  baseHash: string | null;
}

type Toast = { text: string; kind: "info" | "error" };

const errMsg = (e: unknown) => (e instanceof Error ? e.message : String(e));

function getSystemTheme(): "light" | "dark" {
  if (typeof window === "undefined" || !window.matchMedia) return "light";
  return window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
}

export function App({ storageOverride }: { storageOverride?: FileStorage } = {}) {
  const storage = useMemo(() => storageOverride ?? createStorage(), [storageOverride]);

  const [current, setCurrent] = useState<CurrentFile>({
    uri: null,
    name: null,
    baseHash: null,
  });
  const [scene, setScene] = useState<{ key: number; data: ExcalidrawInitialDataState }>(() => ({
    key: 0,
    data: parseScene(EMPTY_SCENE),
  }));
  const [dirty, setDirty] = useState(false);
  const [changedOnDisk, setChangedOnDisk] = useState(false);
  const [busy, setBusy] = useState(false);
  const [recentsOpen, setRecentsOpen] = useState(false);
  const [librariesOpen, setLibrariesOpen] = useState(false);
  const [addedPackIds, setAddedPackIds] = useState<Set<string>>(() => new Set());
  const [menuOpen, setMenuOpen] = useState(false);
  const [recents, setRecents] = useState<RecentFile[]>([]);
  const [toast, setToast] = useState<Toast | null>(null);
  const [systemTheme, setSystemTheme] = useState<"light" | "dark">(getSystemTheme);
  const [prefs, setPrefs] = useState<AppPrefs>({
    theme: "system",
    autosave: false,
    keepScreenOn: false,
  });

  const resolvedTheme: "light" | "dark" = prefs.theme === "system" ? systemTheme : prefs.theme;

  const { ask, dismiss: dismissDialog, isOpen: dialogOpen, view: dialog } = useDialog();

  const apiRef = useRef<ExcalidrawImperativeAPI | null>(null);
  const currentRef = useRef(current);
  currentRef.current = current;
  const dirtyRef = useRef(false);
  const changedOnDiskRef = useRef(false);
  changedOnDiskRef.current = changedOnDisk;
  const baselineRef = useRef("");
  const touchedRef = useRef(false);
  const busyRef = useRef(false);
  const libraryRef = useRef<LibraryItems>([]);
  const libraryTimer = useRef<number>();
  const autosaveTimer = useRef<number>();
  const prefsRef = useRef(prefs);
  prefsRef.current = prefs;
  const resolvedThemeRef = useRef(resolvedTheme);
  resolvedThemeRef.current = resolvedTheme;
  const recentsOpenRef = useRef(recentsOpen);
  recentsOpenRef.current = recentsOpen;
  const librariesOpenRef = useRef(librariesOpen);
  librariesOpenRef.current = librariesOpen;
  const menuOpenRef = useRef(menuOpen);
  menuOpenRef.current = menuOpen;
  const dialogOpenRef = useRef(dialogOpen);
  dialogOpenRef.current = dialogOpen;

  const flash = useCallback((text: string, kind: Toast["kind"] = "info") => {
    setToast({ text, kind });
    window.setTimeout(
      () => setToast((t) => (t?.text === text ? null : t)),
      kind === "error" ? 6000 : 2800,
    );
  }, []);

  const markDirty = useCallback((d: boolean) => {
    dirtyRef.current = d;
    setDirty(d);
  }, []);

  const setBusyFlag = useCallback((b: boolean) => {
    busyRef.current = b;
    setBusy(b);
  }, []);

  const refreshRecents = useCallback(async () => {
    try {
      const items = await storage.listRecents();
      setRecents(items);
    } catch {
      // Non-fatal
    }
  }, [storage]);

  // Watch system dark/light preference.
  useEffect(() => {
    if (!window.matchMedia) return;
    const mq = window.matchMedia("(prefers-color-scheme: dark)");
    const onChange = (e: MediaQueryListEvent) => setSystemTheme(e.matches ? "dark" : "light");
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);

  // Push resolved theme to Excalidraw when changed.
  useEffect(() => {
    apiRef.current?.updateScene({ appState: { theme: resolvedTheme } });
  }, [resolvedTheme]);

  const loadScene = useCallback(
    (uri: string | null, name: string | null, text: string, baseHash: string | null) => {
      const data = parseScene(text);
      data.appState = { ...data.appState, theme: resolvedThemeRef.current };
      data.libraryItems = libraryRef.current;
      touchedRef.current = false;
      baselineRef.current = "";
      markDirty(false);
      setChangedOnDisk(false);
      setCurrent({ uri, name, baseHash });
      setScene((s) => ({ key: s.key + 1, data }));
    },
    [markDirty],
  );

  const serializeCurrent = useCallback(() => {
    const api = apiRef.current;
    if (!api) return null;
    const elements = api.getSceneElements();
    const appState = api.getAppState();
    const files = api.getFiles();
    const signature = contentSignature(api.getSceneElementsIncludingDeleted(), appState);
    const data = serializeScene(elements, appState, files);
    return { data, signature };
  }, []);

  const saveAs = useCallback(
    async (suggestedOverride?: string): Promise<boolean> => {
      const snapshot = serializeCurrent();
      if (!snapshot || busyRef.current) return false;
      setBusyFlag(true);
      try {
        const suggested =
          suggestedOverride ?? suggestedFileName(currentRef.current.name, ".excalidraw");
        const created = await storage.saveAs(suggested, snapshot.data);
        if (!created) return false;
        setCurrent({ uri: created.uri, name: created.name, baseHash: created.hash });
        baselineRef.current = snapshot.signature;
        const api = apiRef.current;
        markDirty(
          api
            ? contentSignature(api.getSceneElementsIncludingDeleted(), api.getAppState()) !==
                snapshot.signature
            : false,
        );
        setChangedOnDisk(false);
        flash(`Saved as ${displayTitle(created.name)}`);
        refreshRecents();
        return true;
      } catch (e) {
        flash(`Save failed: ${errMsg(e)}`, "error");
        return false;
      } finally {
        setBusyFlag(false);
      }
    },
    [flash, markDirty, refreshRecents, serializeCurrent, setBusyFlag, storage],
  );

  const save = useCallback(
    async (opts: { silent?: boolean } = {}): Promise<boolean> => {
      const cur = currentRef.current;
      if (!cur.uri) {
        if (opts.silent) return false;
        return saveAs();
      }
      const snapshot = serializeCurrent();
      if (!snapshot || busyRef.current) return false;

      setBusyFlag(true);
      try {
        let force = false;
        let allowDataLoss = false;
        for (;;) {
          const res = await storage.write({
            uri: cur.uri,
            data: snapshot.data,
            expectedBaseHash: cur.baseHash,
            force,
            allowDataLoss,
          });

          if (res.status === "saved") {
            setCurrent({ uri: cur.uri, name: cur.name, baseHash: res.hash });
            baselineRef.current = snapshot.signature;
            const api = apiRef.current;
            markDirty(
              api
                ? contentSignature(api.getSceneElementsIncludingDeleted(), api.getAppState()) !==
                    snapshot.signature
                : false,
            );
            setChangedOnDisk(false);
            if (!opts.silent) flash("Saved");
            refreshRecents();
            return true;
          }

          if (res.status === "needsConfirmation") {
            if (opts.silent) return false;
            const c = await ask({
              title: "This save would remove content",
              message: res.problems.join("\n"),
              buttons: [
                { label: "Cancel", value: "cancel" },
                { label: "Save anyway", value: "save", kind: "danger" },
              ],
            });
            if (c.value !== "save") return false;
            allowDataLoss = true;
            continue;
          }

          // Conflict
          if (opts.silent) {
            setChangedOnDisk(true);
            return false;
          }
          const name = cur.name ?? "this file";
          const c = await ask({
            title: res.currentHash ? "File changed on disk" : "File was moved or deleted",
            message: res.currentHash
              ? `“${name}” was modified outside Excalidroid since you opened it (e.g. synced from another device). Overwriting replaces that version (a backup is kept locally).`
              : `“${name}” is no longer available at its original location.`,
            buttons: [
              { label: "Cancel", value: "cancel" },
              ...(res.currentHash
                ? [{ label: "Overwrite", value: "overwrite", kind: "danger" as const }]
                : []),
              { label: "Save as a copy", value: "copy", kind: "primary" },
            ],
          });
          if (c.value === "copy") {
            setBusyFlag(false);
            return saveAs(suggestedFileName(`${displayTitle(cur.name)} copy`, ".excalidraw"));
          }
          if (c.value === "overwrite") {
            force = true;
            continue;
          }
          return false;
        }
      } catch (e) {
        if (e instanceof BridgeError && e.code === "PERMISSION_LOST") {
          flash("Write permission was revoked. Use “Save as…” to save a copy.", "error");
        } else {
          flash(`Save failed: ${errMsg(e)}`, "error");
        }
        return false;
      } finally {
        setBusyFlag(false);
      }
    },
    [ask, flash, markDirty, refreshRecents, saveAs, serializeCurrent, setBusyFlag, storage],
  );

  const settleDirty = useCallback(async (): Promise<boolean> => {
    if (!dirtyRef.current) return true;
    const c = await ask({
      title: "Unsaved changes",
      message: `Save changes to “${displayTitle(currentRef.current.name)}” first?`,
      buttons: [
        { label: "Cancel", value: "cancel" },
        { label: "Discard", value: "discard", kind: "danger" },
        { label: "Save", value: "save", kind: "primary" },
      ],
    });
    if (c.value === "discard") return true;
    if (c.value === "save") return save();
    return false;
  }, [ask, save]);

  const openFromPicker = useCallback(async () => {
    if (busyRef.current) return;
    if (!(await settleDirty())) return;
    setRecentsOpen(false);
    setBusyFlag(true);
    try {
      const opened = await storage.open();
      if (!opened) return;
      loadScene(opened.uri, opened.name, opened.data, opened.hash);
      refreshRecents();
    } catch (e) {
      flash(`Could not open file: ${errMsg(e)}`, "error");
    } finally {
      setBusyFlag(false);
    }
  }, [flash, loadScene, refreshRecents, setBusyFlag, settleDirty, storage]);

  const openUri = useCallback(
    async (uri: string, fallbackName?: string) => {
      if (busyRef.current) return;
      if (uri === currentRef.current.uri && !changedOnDiskRef.current) {
        setRecentsOpen(false);
        return;
      }
      if (!(await settleDirty())) return;
      setRecentsOpen(false);
      setBusyFlag(true);
      try {
        const opened = await storage.read(uri);
        loadScene(opened.uri, opened.name, opened.data, opened.hash);
        refreshRecents();
      } catch (e) {
        if (
          e instanceof BridgeError &&
          (e.code === "PERMISSION_LOST" || e.code === "NOT_FOUND")
        ) {
          const c = await ask({
            title: "File unavailable",
            message: `“${fallbackName ?? "This file"}” can no longer be accessed. Remove it from Recents?`,
            buttons: [
              { label: "Keep", value: "cancel" },
              { label: "Remove", value: "remove", kind: "danger" },
            ],
          });
          if (c.value === "remove") {
            await storage.removeRecent(uri);
            refreshRecents();
          }
        } else {
          flash(`Could not open file: ${errMsg(e)}`, "error");
        }
      } finally {
        setBusyFlag(false);
      }
    },
    [ask, flash, loadScene, refreshRecents, setBusyFlag, settleDirty, storage],
  );

  const newDiagram = useCallback(async () => {
    if (busyRef.current) return;
    if (!(await settleDirty())) return;
    setRecentsOpen(false);
    loadScene(null, null, EMPTY_SCENE, null);
  }, [loadScene, settleDirty]);

  const handleExportPng = useCallback(
    async (share: boolean) => {
      const api = apiRef.current;
      if (!api || busyRef.current) return;
      setBusyFlag(true);
      try {
        const b64 = await exportPngBase64(api.getSceneElements(), api.getAppState(), api.getFiles());
        const fileName = suggestedFileName(currentRef.current.name, ".png");
        if (share) {
          await storage.shareFile({ fileName, mimeType: "image/png", data: b64, isBase64: true });
        } else {
          const ok = await storage.exportFile({
            suggestedName: fileName,
            mimeType: "image/png",
            data: b64,
            isBase64: true,
          });
          if (ok) flash(`Exported ${fileName}`);
        }
      } catch (e) {
        flash(`PNG export failed: ${errMsg(e)}`, "error");
      } finally {
        setBusyFlag(false);
      }
    },
    [flash, setBusyFlag, storage],
  );

  const handleExportSvg = useCallback(
    async (share: boolean) => {
      const api = apiRef.current;
      if (!api || busyRef.current) return;
      setBusyFlag(true);
      try {
        const svg = await exportSvgString(api.getSceneElements(), api.getAppState(), api.getFiles());
        const fileName = suggestedFileName(currentRef.current.name, ".svg");
        if (share) {
          await storage.shareFile({
            fileName,
            mimeType: "image/svg+xml",
            data: svg,
            isBase64: false,
          });
        } else {
          const ok = await storage.exportFile({
            suggestedName: fileName,
            mimeType: "image/svg+xml",
            data: svg,
            isBase64: false,
          });
          if (ok) flash(`Exported ${fileName}`);
        }
      } catch (e) {
        flash(`SVG export failed: ${errMsg(e)}`, "error");
      } finally {
        setBusyFlag(false);
      }
    },
    [flash, setBusyFlag, storage],
  );

  const updatePref = useCallback(
    async <K extends keyof AppPrefs>(key: K, value: AppPrefs[K]) => {
      setPrefs((p) => ({ ...p, [key]: value }));
      try {
        await storage.setPref(key, value);
      } catch (e) {
        flash(`Could not save setting: ${errMsg(e)}`, "error");
      }
    },
    [flash, storage],
  );

  // ---- Change tracking & optional autosave ----

  const onChange = useCallback(
    (elements: readonly OrderedExcalidrawElement[], appState: AppState, _files: BinaryFiles) => {
      const sig = contentSignature(elements, appState);
      if (!touchedRef.current) baselineRef.current = sig;
      const d = sig !== baselineRef.current;
      if (d !== dirtyRef.current) markDirty(d);

      if (d && prefsRef.current.autosave && currentRef.current.uri && !changedOnDiskRef.current) {
        window.clearTimeout(autosaveTimer.current);
        autosaveTimer.current = window.setTimeout(() => {
          if (dirtyRef.current && prefsRef.current.autosave && currentRef.current.uri) {
            save({ silent: true });
          }
        }, 2000);
      }
    },
    [markDirty, save],
  );

  const onLibraryChange = useCallback(
    (items: LibraryItems) => {
      libraryRef.current = items;
      const presentIds = new Set(items.map((i) => i.id));
      const matchedPacks = new Set<string>();
      for (const pack of STARTER_PACKS) {
        if (pack.items.every((item) => presentIds.has(item.id))) {
          matchedPacks.add(pack.id);
        }
      }
      setAddedPackIds(matchedPacks);
      window.clearTimeout(libraryTimer.current);
      libraryTimer.current = window.setTimeout(() => {
        storage
          .saveLibrary(serializeLibraryAsJSON(items))
          .catch((e) => flash(`Library not saved: ${errMsg(e)}`, "error"));
      }, 500);
    },
    [flash, storage],
  );

  const mergeLibraryItems = useCallback(
    async (items: LibraryItems, label: string) => {
      const api = apiRef.current;
      if (!api) return;
      try {
        await api.updateLibrary({
          libraryItems: items,
          merge: true,
          openLibraryMenu: true,
        });
        flash(`Added ${label} to library`);
      } catch (e) {
        flash(`Could not add library: ${errMsg(e)}`, "error");
      }
    },
    [flash],
  );

  const handleAddStarterPack = useCallback(
    async (pack: StarterPack) => {
      const restored = restoreLibraryItems(pack.items, "published");
      setLibrariesOpen(false);
      await mergeLibraryItems(restored, pack.name);
    },
    [mergeLibraryItems],
  );

  const handleImportLibraryFile = useCallback(async () => {
    try {
      const picked = await storage.importLibraryFile();
      if (!picked) return;
      const items = parseLibraryFile(picked.content);
      setLibrariesOpen(false);
      await mergeLibraryItems(items, `${items.length} item(s) from ${picked.name}`);
    } catch (e) {
      flash(`Import failed: ${errMsg(e)}`, "error");
    }
  }, [flash, mergeLibraryItems, storage]);

  const handleBrowseLibraries = useCallback(
    async (url: string) => {
      try {
        await storage.openExternal(url);
      } catch (e) {
        flash(`Could not open browser: ${errMsg(e)}`, "error");
      }
    },
    [flash, storage],
  );

  // ---- Startup ----

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const [loadedPrefs, libContent, incoming] = await Promise.all([
          storage.getPrefs(),
          storage.loadLibrary(),
          storage.getIncomingIntent(),
        ]);
        if (!active) return;
        setPrefs(loadedPrefs);
        if (libContent) {
          try {
            const parsed = JSON.parse(libContent);
            libraryRef.current = restoreLibraryItems(
              parsed.libraryItems ?? parsed.library ?? [],
              "unpublished",
            );
            const presentIds = new Set(libraryRef.current.map((i) => i.id));
            setAddedPackIds(
              new Set(
                STARTER_PACKS.filter((p) => p.items.every((it) => presentIds.has(it.id))).map(
                  (p) => p.id,
                ),
              ),
            );
            setScene((s) => ({ ...s, data: { ...s.data, libraryItems: libraryRef.current } }));
          } catch {
            // Ignore malformed library file
          }
        }
        await refreshRecents();
        if (incoming?.uri) {
          await openUri(incoming.uri, incoming.name);
        }
      } catch (e) {
        if (active) flash(`Startup error: ${errMsg(e)}`, "error");
      }
    })();
    return () => {
      active = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // ---- Native events: incomingIntent, resumed, backPressed ----

  const checkOnResume = useCallback(async () => {
    refreshRecents();
    const cur = currentRef.current;
    if (!cur.uri || !cur.baseHash || busyRef.current) return;
    try {
      const diskHash = await storage.fingerprint(cur.uri);
      const action = decideResumeAction({
        baseHash: cur.baseHash,
        diskHash,
        isDirty: dirtyRef.current,
      });
      if (action === "reload") {
        const doc = await storage.read(cur.uri);
        loadScene(doc.uri, doc.name, doc.data, doc.hash);
        flash("Reloaded: file changed on disk");
      } else if (action === "flag-conflict") {
        setChangedOnDisk(true);
      }
    } catch {
      // Ignore transient provider errors on resume
    }
  }, [flash, loadScene, refreshRecents, storage]);

  useEffect(() => {
    const unsubIntent = storage.onIncomingIntent((intent) => {
      openUri(intent.uri, intent.name);
    });
    const unsubResume = storage.onResumed(() => {
      checkOnResume();
    });
    const unsubBack = storage.onBackPressed(async () => {
      if (dialogOpenRef.current) {
        dismissDialog();
        return;
      }
      if (librariesOpenRef.current) {
        setLibrariesOpen(false);
        return;
      }
      if (menuOpenRef.current) {
        setMenuOpen(false);
        return;
      }
      if (recentsOpenRef.current) {
        setRecentsOpen(false);
        return;
      }
      if (await settleDirty()) {
        await storage.confirmExit();
      }
    });
    const onFocus = () => checkOnResume();
    window.addEventListener("focus", onFocus);
    return () => {
      unsubIntent();
      unsubResume();
      unsubBack();
      window.removeEventListener("focus", onFocus);
    };
  }, [checkOnResume, dismissDialog, openUri, settleDirty, storage]);

  // ---- Keyboard shortcuts (Bluetooth keyboard / Chromebook / desktop dev) ----

  useEffect(() => {
    const isMac = /Mac|iPhone|iPad/.test(navigator.platform);
    const onKey = (e: KeyboardEvent) => {
      const mod = isMac ? e.metaKey && !e.ctrlKey : e.ctrlKey && !e.metaKey;
      if (!mod || e.altKey) return;
      const k = e.key.toLowerCase();
      if (k === "s") {
        e.preventDefault();
        e.stopPropagation();
        if (e.shiftKey) saveAs();
        else save();
      } else if (k === "o" && !e.shiftKey) {
        e.preventDefault();
        e.stopPropagation();
        openFromPicker();
      } else if (k === "n" && !e.shiftKey) {
        e.preventDefault();
        e.stopPropagation();
        newDiagram();
      }
    };
    window.addEventListener("keydown", onKey, true);
    return () => window.removeEventListener("keydown", onKey, true);
  }, [newDiagram, openFromPicker, save, saveAs]);

  // Warn before closing tab in desktop dev mode.
  useEffect(() => {
    const onBeforeUnload = (e: BeforeUnloadEvent) => {
      if (!dirtyRef.current) return;
      e.preventDefault();
      e.returnValue = "";
    };
    window.addEventListener("beforeunload", onBeforeUnload);
    return () => window.removeEventListener("beforeunload", onBeforeUnload);
  }, []);

  const title = displayTitle(current.name);
  const touch = () => {
    touchedRef.current = true;
  };

  return (
    <div className={`app theme-${resolvedTheme}`}>
      <TopBar
        title={title}
        dirty={dirty}
        changedOnDisk={changedOnDisk}
        busy={busy}
        menuOpen={menuOpen}
        prefs={prefs}
        onToggleRecents={() => {
          setMenuOpen(false);
          refreshRecents();
          setRecentsOpen((o) => !o);
        }}
        onOpen={openFromPicker}
        onSave={() => save()}
        onToggleMenu={() => setMenuOpen((o) => !o)}
        onCloseMenu={() => setMenuOpen(false)}
        onNew={newDiagram}
        onSaveAs={() => saveAs()}
        onExportPng={() => handleExportPng(false)}
        onSharePng={() => handleExportPng(true)}
        onExportSvg={() => handleExportSvg(false)}
        onShareSvg={() => handleExportSvg(true)}
        onOpenLibraries={() => setLibrariesOpen(true)}
        onChangeTheme={(t: ThemePreference) => updatePref("theme", t)}
        onToggleAutosave={() => updatePref("autosave", !prefs.autosave)}
        onToggleKeepScreenOn={() => updatePref("keepScreenOn", !prefs.keepScreenOn)}
      />

      <div
        className="canvas"
        onPointerDownCapture={touch}
        onKeyDownCapture={touch}
        onPasteCapture={touch}
        onDropCapture={touch}
      >
        <Excalidraw
          key={scene.key}
          initialData={scene.data}
          theme={resolvedTheme}
          excalidrawAPI={(api) => {
            apiRef.current = api;
          }}
          onChange={onChange}
          onLibraryChange={onLibraryChange}
          name={title}
          aiEnabled={false}
          UIOptions={{
            canvasActions: {
              loadScene: false,
              saveToActiveFile: false,
              export: false,
              saveAsImage: false,
              toggleTheme: false,
            },
          }}
        >
          <MainMenu>
            <MainMenu.Item onSelect={newDiagram}>New diagram</MainMenu.Item>
            <MainMenu.Item onSelect={openFromPicker}>Open file…</MainMenu.Item>
            <MainMenu.Item onSelect={() => save()}>Save</MainMenu.Item>
            <MainMenu.Item onSelect={() => saveAs()}>Save as…</MainMenu.Item>
            <MainMenu.Separator />
            <MainMenu.Item onSelect={() => handleExportPng(false)}>Export PNG (2×)</MainMenu.Item>
            <MainMenu.Item onSelect={() => handleExportSvg(false)}>Export SVG</MainMenu.Item>
            <MainMenu.Separator />
            <MainMenu.DefaultItems.SearchMenu />
            <MainMenu.DefaultItems.Help />
            <MainMenu.DefaultItems.ClearCanvas />
            <MainMenu.DefaultItems.ChangeCanvasBackground />
          </MainMenu>
        </Excalidraw>
      </div>

      {toast && (
        <div className={`toast-banner ${toast.kind}`} role="status">
          {toast.text}
        </div>
      )}

      <RecentsSheet
        open={recentsOpen}
        recents={recents}
        currentUri={current.uri}
        onClose={() => setRecentsOpen(false)}
        onOpenRecent={(item) => openUri(item.uri, item.name)}
        onRemoveRecent={async (uri) => {
          await storage.removeRecent(uri);
          refreshRecents();
        }}
        onPickOpen={openFromPicker}
        onNew={newDiagram}
      />

      <LibrariesSheet
        open={librariesOpen}
        addedPackIds={addedPackIds}
        onClose={() => setLibrariesOpen(false)}
        onAddPack={handleAddStarterPack}
        onImportFile={handleImportLibraryFile}
        onBrowseOnline={handleBrowseLibraries}
      />

      {dialog}
    </div>
  );
}
