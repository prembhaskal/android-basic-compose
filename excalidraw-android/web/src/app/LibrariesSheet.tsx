import {
  EXCALIDRAW_LIBRARIES_URL,
  STARTER_PACKS,
  type StarterPack,
} from "../model/starterLibraries";

interface LibrariesSheetProps {
  open: boolean;
  addedPackIds: ReadonlySet<string>;
  onClose: () => void;
  onAddPack: (pack: StarterPack) => void;
  onImportFile: () => void;
  onBrowseOnline: (url: string) => void;
}

export function LibrariesSheet({
  open,
  addedPackIds,
  onClose,
  onAddPack,
  onImportFile,
  onBrowseOnline,
}: LibrariesSheetProps) {
  if (!open) return null;

  return (
    <div
      className="dialog-backdrop"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="dialog libraries-dialog" role="dialog" aria-modal="true" aria-label="Libraries">
        <div className="libraries-header">
          <h2>Libraries</h2>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>

        <div className="libraries-section">
          <div className="menu-section-label">Offline starter packs</div>
          {STARTER_PACKS.map((pack) => {
            const added = addedPackIds.has(pack.id);
            return (
              <div key={pack.id} className="pack-card">
                <div className="pack-info">
                  <div className="pack-name">{pack.name}</div>
                  <div className="pack-desc">{pack.description}</div>
                </div>
                <button
                  type="button"
                  className={added ? "" : "primary"}
                  onClick={() => onAddPack(pack)}
                >
                  {added ? "Added" : "Add"}
                </button>
              </div>
            );
          })}
        </div>

        <div className="menu-sep" />

        <div className="libraries-section">
          <div className="menu-section-label">More libraries</div>
          <p className="muted libraries-hint">
            Download any <code>.excalidrawlib</code> pack in your browser, then import it here to
            keep it offline.
          </p>
          <div className="libraries-actions">
            <button type="button" className="primary" onClick={onImportFile}>
              Import .excalidrawlib…
            </button>
            <button
              type="button"
              onClick={() => onBrowseOnline(EXCALIDRAW_LIBRARIES_URL)}
            >
              Browse libraries.excalidraw.com ↗
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
