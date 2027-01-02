import { useEffect, useRef } from "react";
import type { AppPrefs, ThemePreference } from "../storage";

interface TopBarProps {
  title: string;
  dirty: boolean;
  changedOnDisk: boolean;
  busy: boolean;
  menuOpen: boolean;
  prefs: AppPrefs;
  onToggleRecents: () => void;
  onOpen: () => void;
  onSave: () => void;
  onToggleMenu: () => void;
  onCloseMenu: () => void;
  onNew: () => void;
  onSaveAs: () => void;
  onExportPng: () => void;
  onSharePng: () => void;
  onExportSvg: () => void;
  onShareSvg: () => void;
  onOpenLibraries: () => void;
  onChangeTheme: (theme: ThemePreference) => void;
  onToggleAutosave: () => void;
  onToggleKeepScreenOn: () => void;
}

export function TopBar({
  title,
  dirty,
  changedOnDisk,
  busy,
  menuOpen,
  prefs,
  onToggleRecents,
  onOpen,
  onSave,
  onToggleMenu,
  onCloseMenu,
  onNew,
  onSaveAs,
  onExportPng,
  onSharePng,
  onExportSvg,
  onShareSvg,
  onOpenLibraries,
  onChangeTheme,
  onToggleAutosave,
  onToggleKeepScreenOn,
}: TopBarProps) {
  const menuRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!menuOpen) return;
    const onPointerDown = (e: PointerEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        onCloseMenu();
      }
    };
    window.addEventListener("pointerdown", onPointerDown, true);
    return () => window.removeEventListener("pointerdown", onPointerDown, true);
  }, [menuOpen, onCloseMenu]);

  const runAndClose = (fn: () => void) => {
    onCloseMenu();
    fn();
  };

  return (
    <header className="topbar">
      <button
        type="button"
        className="icon-btn"
        onClick={onToggleRecents}
        aria-label="Recent files"
        title="Recents"
      >
        ☰
      </button>

      <div className="title-wrap">
        <span className="title" title={title}>
          {title}
        </span>
        {dirty && (
          <span className="dirty-dot" title="Unsaved changes" aria-label="Unsaved changes">
            ●
          </span>
        )}
        {changedOnDisk && (
          <span className="changed-pill" title="File changed externally; saving will prompt">
            Changed
          </span>
        )}
      </div>

      <div className="topbar-actions">
        <button type="button" onClick={onOpen} disabled={busy}>
          Open
        </button>
        <button type="button" className="primary" onClick={onSave} disabled={busy}>
          Save
        </button>

        <div className="menu-anchor" ref={menuRef}>
          <button
            type="button"
            className="icon-btn"
            onClick={onToggleMenu}
            aria-label="More actions"
            aria-expanded={menuOpen}
          >
            ⋮
          </button>
          {menuOpen && (
            <div className="overflow-menu" role="menu">
              <button type="button" role="menuitem" onClick={() => runAndClose(onNew)}>
                New diagram
              </button>
              <button type="button" role="menuitem" onClick={() => runAndClose(onSaveAs)}>
                Save as…
              </button>
              <div className="menu-sep" />
              <button type="button" role="menuitem" onClick={() => runAndClose(onExportPng)}>
                Export PNG (2×)
              </button>
              <button type="button" role="menuitem" onClick={() => runAndClose(onSharePng)}>
                Share PNG…
              </button>
              <button type="button" role="menuitem" onClick={() => runAndClose(onExportSvg)}>
                Export SVG
              </button>
              <button type="button" role="menuitem" onClick={() => runAndClose(onShareSvg)}>
                Share SVG…
              </button>
              <div className="menu-sep" />
              <button type="button" role="menuitem" onClick={() => runAndClose(onOpenLibraries)}>
                Libraries…
              </button>
              <div className="menu-sep" />
              <div className="menu-section-label">Theme</div>
              <div className="theme-row">
                {(["system", "light", "dark"] as const).map((t) => (
                  <button
                    key={t}
                    type="button"
                    className={`theme-chip ${prefs.theme === t ? "active" : ""}`}
                    onClick={() => onChangeTheme(t)}
                  >
                    {t[0].toUpperCase() + t.slice(1)}
                  </button>
                ))}
              </div>
              <label className="menu-toggle">
                <input
                  type="checkbox"
                  checked={prefs.autosave}
                  onChange={onToggleAutosave}
                />
                <span>Autosave</span>
              </label>
              <label className="menu-toggle">
                <input
                  type="checkbox"
                  checked={prefs.keepScreenOn}
                  onChange={onToggleKeepScreenOn}
                />
                <span>Keep screen awake</span>
              </label>
            </div>
          )}
        </div>
      </div>
    </header>
  );
}
