import { useCallback, useEffect, useRef, useState } from "react";

export interface DialogButton {
  label: string;
  value: string;
  kind?: "primary" | "danger";
}

export interface DialogSpec {
  title: string;
  message?: string;
  input?: { initial: string; placeholder?: string };
  buttons: DialogButton[];
}

export interface DialogResult {
  value: string;
  text: string;
}

type Pending = DialogSpec & { resolve: (r: DialogResult) => void };

/** Promise-based modal dialogs supporting multi-choice prompts (conflict, unsaved, data-loss). */
export function useDialog() {
  const [pending, setPending] = useState<Pending | null>(null);

  const ask = useCallback(
    (spec: DialogSpec) => new Promise<DialogResult>((resolve) => setPending({ ...spec, resolve })),
    [],
  );

  const dismiss = useCallback(() => {
    setPending((p) => {
      if (p) p.resolve({ value: "cancel", text: "" });
      return null;
    });
  }, []);

  const view = pending ? (
    <DialogView
      spec={pending}
      onDone={(r) => {
        setPending(null);
        pending.resolve(r);
      }}
    />
  ) : null;

  return { ask, dismiss, isOpen: pending !== null, view };
}

function DialogView({ spec, onDone }: { spec: DialogSpec; onDone: (r: DialogResult) => void }) {
  const [text, setText] = useState(spec.input?.initial ?? "");
  const inputRef = useRef<HTMLInputElement>(null);
  const defaultButton = spec.buttons[spec.buttons.length - 1];

  useEffect(() => {
    inputRef.current?.select();
  }, []);

  const onKeyDown = (e: React.KeyboardEvent) => {
    e.stopPropagation();
    if (e.key === "Escape") onDone({ value: "cancel", text });
    if (e.key === "Enter") onDone({ value: defaultButton.value, text });
  };

  return (
    <div
      className="dialog-backdrop"
      onKeyDown={onKeyDown}
      onClick={(e) => {
        if (e.target === e.currentTarget) onDone({ value: "cancel", text });
      }}
    >
      <div
        className="dialog"
        role="dialog"
        aria-modal="true"
        tabIndex={-1}
        ref={(el) => !spec.input && el?.focus()}
      >
        <h2>{spec.title}</h2>
        {spec.message && <p>{spec.message}</p>}
        {spec.input && (
          <input
            ref={inputRef}
            value={text}
            placeholder={spec.input.placeholder}
            onChange={(e) => setText(e.target.value)}
            autoFocus
          />
        )}
        <div className="dialog-buttons">
          {spec.buttons.map((b) => (
            <button
              key={b.value}
              type="button"
              className={b.kind ?? ""}
              onClick={() => onDone({ value: b.value, text })}
            >
              {b.label}
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}
