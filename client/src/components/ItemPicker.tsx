import { useEffect, useMemo, useRef, useState } from "react";
import type { CaseItemType, ItemKind } from "../types";
import { KindTag } from "./ui";

export interface PickableItem {
  itemType: CaseItemType;
  /** What the rep thinks of it as: a kit, an implant or an instrument. */
  kind: ItemKind;
  itemId: string;
  name: string;
  /** Extra words to match on that are not shown, e.g. specialty or manufacturer. */
  keywords: string;
}

/**
 * A searchable single-select. A native <select> cannot be typed into, and the
 * catalogue is already tens of entries; it will be thousands at a real customer.
 *
 * The list floats above the page (position: fixed, placed under the input), so
 * a table or card around it can never clip it or make it scroll inside itself.
 */
export function ItemPicker({
  items,
  value,
  onChange,
  placeholder = "Search…",
}: {
  items: PickableItem[];
  value: PickableItem | null;
  onChange: (item: PickableItem) => void;
  placeholder?: string;
}) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [highlighted, setHighlighted] = useState(0);
  const [box, setBox] = useState<{ left: number; top: number; width: number; maxHeight: number; above: boolean } | null>(null);
  const wrapper = useRef<HTMLDivElement>(null);
  const input = useRef<HTMLInputElement>(null);

  // Clicking anywhere else closes the list and restores the chosen label.
  useEffect(() => {
    function onDocumentClick(event: MouseEvent) {
      if (wrapper.current && !wrapper.current.contains(event.target as Node)) {
        setOpen(false);
        setQuery("");
      }
    }
    document.addEventListener("mousedown", onDocumentClick);
    return () => document.removeEventListener("mousedown", onDocumentClick);
  }, []);

  // Keep the floating list attached to the input while the page scrolls or resizes.
  useEffect(() => {
    if (!open) return;
    const place = () => {
      const r = input.current?.getBoundingClientRect();
      if (!r) return;
      const below = window.innerHeight - r.bottom - 12;
      const above = r.top - 12;
      const flip = below < 220 && above > below;
      setBox({
        left: r.left,
        width: r.width,
        top: flip ? Math.max(8, r.top - 4 - Math.min(320, above)) : r.bottom + 4,
        maxHeight: Math.min(320, flip ? above : below),
        above: flip,
      });
    };
    place();
    window.addEventListener("scroll", place, true);
    window.addEventListener("resize", place);
    return () => {
      window.removeEventListener("scroll", place, true);
      window.removeEventListener("resize", place);
    };
  }, [open]);

  const matches = useMemo(() => {
    const needle = query.trim().toLowerCase();
    const pool = needle ? items.filter((i) => `${i.name} ${i.keywords}`.toLowerCase().includes(needle)) : items;
    return pool.slice(0, 80);
  }, [items, query]);

  useEffect(() => setHighlighted(0), [query]);

  function choose(item: PickableItem) {
    onChange(item);
    setQuery("");
    setOpen(false);
  }

  return (
    <div className="picker" ref={wrapper}>
      <input
        ref={input}
        value={open ? query : value?.name ?? ""}
        placeholder={value ? value.name : placeholder}
        onFocus={() => setOpen(true)}
        onChange={(e) => {
          setQuery(e.target.value);
          setOpen(true);
        }}
        onKeyDown={(e) => {
          if (e.key === "ArrowDown") {
            e.preventDefault();
            setOpen(true);
            setHighlighted((h) => Math.min(h + 1, matches.length - 1));
          } else if (e.key === "ArrowUp") {
            e.preventDefault();
            setHighlighted((h) => Math.max(h - 1, 0));
          } else if (e.key === "Enter" && open && matches[highlighted]) {
            e.preventDefault();
            choose(matches[highlighted]);
          } else if (e.key === "Escape") {
            setOpen(false);
            setQuery("");
          }
        }}
      />

      {open && box && (
        <div
          className="picker-list"
          style={{ position: "fixed", left: box.left, top: box.top, width: Math.max(box.width, 300), maxHeight: box.maxHeight }}
          // Commit on mousedown, before the input can blur and tear the list
          // down: a plain onClick never arrives, because the option it was
          // aimed at has already been unmounted.
          onMouseDown={(e) => e.preventDefault()}
        >
          {matches.length === 0 ? (
            <div className="picker-empty">{query ? <>Nothing matches “{query}”</> : "Nothing of this type"}</div>
          ) : (
            matches.map((item, index) => (
              <button
                key={`${item.itemType}:${item.itemId}`}
                type="button"
                className={`picker-option ${index === highlighted ? "on" : ""}`}
                onMouseEnter={() => setHighlighted(index)}
                onMouseDown={(e) => {
                  e.preventDefault();
                  choose(item);
                }}
              >
                <span>{item.name}</span>
                <KindTag kind={item.kind} />
              </button>
            ))
          )}
        </div>
      )}
    </div>
  );
}
