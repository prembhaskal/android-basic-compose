import { displayTitle } from "../model/scene";
import type { RecentFile } from "../storage";

interface RecentsSheetProps {
  open: boolean;
  recents: RecentFile[];
  currentUri: string | null;
  onClose: () => void;
  onOpenRecent: (item: RecentFile) => void;
  onRemoveRecent: (uri: string) => void;
  onPickOpen: () => void;
  onNew: () => void;
}

function formatTime(ms: number): string {
  if (!ms) return "";
  try {
    return new Date(ms).toLocaleString(undefined, {
      month: "short",
      day: "numeric",
      hour: "2-digit",
      minute: "2-digit",
    });
  } catch {
    return "";
  }
}

export function RecentsSheet({
  open,
  recents,
  currentUri,
  onClose,
  onOpenRecent,
  onRemoveRecent,
  onPickOpen,
  onNew,
}: RecentsSheetProps) {
  if (!open) return null;

  return (
    <div
      className="sheet-backdrop"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <aside className="sheet" role="dialog" aria-modal="true" aria-label="Recent files">
        <div className="sheet-header">
          <h2>Recents</h2>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>

        <div className="sheet-actions">
          <button type="button" className="primary" onClick={onPickOpen}>
            Open file…
          </button>
          <button type="button" onClick={onNew}>
            New diagram
          </button>
        </div>

        <div className="sheet-list">
          {recents.length === 0 ? (
            <p className="muted pad">No recent files yet. Tap “Open file…” to pick a diagram.</p>
          ) : (
            <ul>
              {recents.map((item) => {
                const active = item.uri === currentUri;
                return (
                  <li key={item.uri} className={`recent-row ${active ? "active" : ""}`}>
                    <button
                      type="button"
                      className="recent-open"
                      onClick={() => onOpenRecent(item)}
                    >
                      <span className="recent-name">{displayTitle(item.name)}</span>
                      <span className="recent-meta">
                        {item.available ? formatTime(item.lastOpened) : "Unavailable"}
                      </span>
                    </button>
                    {!item.available && (
                      <button
                        type="button"
                        className="danger recent-remove"
                        onClick={() => onRemoveRecent(item.uri)}
                        aria-label={`Remove ${item.name}`}
                      >
                        Remove
                      </button>
                    )}
                  </li>
                );
              })}
            </ul>
          )}
        </div>
      </aside>
    </div>
  );
}
