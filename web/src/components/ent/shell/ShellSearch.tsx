"use client";

import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from "react";
import { useRouter } from "next/navigation";
import { SearchIcon, cn } from "@kiwiply/ui";
import type { MeTenant } from "@/lib/ent/workspaces";
import { searchPages } from "@/lib/ent/shell";
import { searchDirectory } from "@/lib/ent/global-search";

export const SEARCH_PLACEHOLDER = "Search pages and records (Ctrl+K)";
export const SEARCH_HONESTY = "Searches pages, employees, consultants, clients and jobs you can open.";

/**
 * The global search box (16 s2.1). Command-palette behaviour over the member's permitted pages and directory records: type, arrow keys,
 * Enter to go, Esc to close. The API remains the permission gate for record results.
 */
export default function ShellSearch({
  me,
  inputId,
  autoFocus,
  onDone,
  className,
}: {
  me: MeTenant;
  inputId?: string;
  autoFocus?: boolean;
  /** Called after a result is chosen or Esc closes it (the phone overlay closes itself). */
  onDone?: () => void;
  className?: string;
}) {
  const router = useRouter();
  const [q, setQ] = useState("");
  const [open, setOpen] = useState(false);
  const [index, setIndex] = useState(0);
  const [recordHits, setRecordHits] = useState<Awaited<ReturnType<typeof searchDirectory>>>([]);
  const [searching, setSearching] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const listId = useId();
  const pageHits = useMemo(() => searchPages(me, q), [me, q]);
  const hits = useMemo(() => [...pageHits.slice(0, 4), ...recordHits].slice(0, 8), [pageHits, recordHits]);

  useEffect(() => {
    const query = q.trim();
    let current = true;
    if (query.length < 2) return () => { current = false; };
    const timer = window.setTimeout(() => {
      if (!current) return;
      setRecordHits([]);
      setSearching(true);
      void searchDirectory(me, query).then((next) => {
        if (current) setRecordHits(next);
      }).finally(() => {
        if (current) setSearching(false);
      });
    }, 150);
    return () => {
      current = false;
      window.clearTimeout(timer);
    };
  }, [me, q]);

  useEffect(() => {
    if (!open) return;
    const onDown = (e: MouseEvent) => {
      if (!root.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", onDown);
    return () => document.removeEventListener("mousedown", onDown);
  }, [open]);

  const go = (href: string) => {
    setOpen(false);
    setQ("");
    setRecordHits([]);
    setSearching(false);
    router.push(href);
    onDone?.();
  };

  const onKey = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === "ArrowDown") {
      e.preventDefault();
      setOpen(true);
      setIndex((i) => (hits.length ? (i + 1) % hits.length : 0));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setIndex((i) => (hits.length ? (i - 1 + hits.length) % hits.length : 0));
    } else if (e.key === "Enter") {
      const hit = hits[Math.min(index, Math.max(0, hits.length - 1))];
      if (open && hit) {
        e.preventDefault();
        go(hit.href);
      }
    } else if (e.key === "Escape") {
      if (open) e.stopPropagation();
      setOpen(false);
      onDone?.();
    }
  };

  const activeIndex = Math.min(index, Math.max(0, hits.length - 1));
  const active = hits[activeIndex];
  return (
    <div ref={root} className={cn("relative w-full", className)} data-shell-search>
      <div className="ent-search flex items-center gap-2.5 px-3.5 transition-colors focus-within:border-accent focus-within:bg-paper">
        <SearchIcon size={18} className="flex-none text-accent" />
        <input
          id={inputId}
          type="search"
          role="combobox"
          aria-label="Search"
          aria-expanded={open}
          aria-controls={listId}
          aria-autocomplete="list"
          aria-activedescendant={open && active ? `${listId}-${activeIndex}` : undefined}
          autoComplete="off"
          autoFocus={autoFocus}
          placeholder={SEARCH_PLACEHOLDER}
          value={q}
          onChange={(e) => {
            const next = e.target.value;
            setQ(next);
            setRecordHits([]);
            setSearching(next.trim().length >= 2);
            setIndex(0);
            setOpen(true);
          }}
          onFocus={() => setOpen(true)}
          onKeyDown={onKey}
          className="min-w-0 flex-1 bg-transparent text-[length:inherit] text-ink placeholder:text-[color:var(--ent-soft)] focus:outline-none [&::-webkit-search-cancel-button]:hidden"
        />
      </div>
      {open ? (
        <div className="absolute inset-x-0 top-[calc(100%+6px)] z-50 overflow-hidden rounded-xl border border-line bg-paper shadow-[var(--shadow-lg,0_12px_40px_rgb(0_0_0/0.14))]">
          <ul id={listId} role="listbox" aria-label="Search results" className="max-h-72 overflow-y-auto scroll-slim p-1.5">
            {hits.length === 0 ? (
              <li role="presentation" className="px-3 py-4 text-center text-[13px] text-muted">
                {searching ? "Searching…" : <>No matching pages or records for &ldquo;{q}&rdquo;.</>}
              </li>
            ) : (
              hits.map((h, i) => (
                <li
                  key={h.key}
                  id={`${listId}-${i}`}
                  role="option"
                  aria-selected={i === activeIndex}
                  onMouseEnter={() => setIndex(i)}
                  onMouseDown={(e) => e.preventDefault()}
                  onClick={() => go(h.href)}
                  className={cn("flex cursor-pointer items-center justify-between gap-3 rounded-lg px-3 py-2 text-[14px]", i === activeIndex ? "bg-accent-soft text-accent-deep" : "text-ink")}
                >
                  <span className="truncate font-medium">{h.label}</span>
                  <span className="flex-none text-[12px] text-muted">{h.workspace}</span>
                </li>
              ))
            )}
          </ul>
          <p data-search-note className="border-t border-line bg-paper-2 px-3 py-2 text-[12px] leading-snug text-muted">
            {SEARCH_HONESTY}
          </p>
        </div>
      ) : null}
    </div>
  );
}
