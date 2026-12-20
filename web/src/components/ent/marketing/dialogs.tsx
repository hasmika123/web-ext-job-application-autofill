"use client";

/* eslint-disable react-hooks/set-state-in-effect -- data loaders: the effect starts a fetch and the answer is stored (the pattern of the other admin pages) */

import { useEffect, useMemo, useRef, useState } from "react";
import { Button, Dialog, EmptyState, ErrorState, Input, MemberAvatar, Select, Skeleton, TableSkeleton } from "@kiwiply/ui";
import { Check, PriorityPill } from "./parts";
import {
  errorSentence,
  marketingApi,
  overText,
  type Marketer,
  type Option,
  type OverCapacity,
  type Row,
  type WorkloadReport,
  type Visibility,
  DEFAULT_MARKETER_VISIBILITY_KEYS,
  MARKETER_VISIBILITY_AREAS,
} from "@/lib/ent/marketing-assignments";

/** What a dialog's submit answers: done, or a sentence to show, or the over-capacity figures (the dialog then offers "Assign anyway"). */
export type SubmitOutcome = { ok: true } | { ok: false; error: string; over?: OverCapacity };

/** Edit the O6 areas for one current assignment. The server remains the authority for keys, scope, audit and notices. */
export function VisibilityDialog({
  open,
  onClose,
  orgId,
  consultantId,
  marketerName,
  onSaved,
}: {
  open: boolean;
  onClose: () => void;
  orgId: number;
  consultantId: number | null;
  marketerName: string;
  onSaved: () => void;
}) {
  if (!open || consultantId == null) return null;
  const id = consultantId;
  return <VisibilityInner onClose={onClose} orgId={orgId} consultantId={id} marketerName={marketerName} onSaved={onSaved} />;
}

type VisibilityInnerProps = Omit<Parameters<typeof VisibilityDialog>[0], "open" | "consultantId"> & { consultantId: number };

function VisibilityInner({ onClose, orgId, consultantId, marketerName, onSaved }: VisibilityInnerProps) {
  const [state, setState] = useState<{ status: "loading" } | { status: "error"; message: string } | { status: "ok"; data: Visibility }>({ status: "loading" });
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let alive = true;
    setState({ status: "loading" });
    void marketingApi.visibility(orgId, consultantId).then((r) => {
      if (!alive) return;
      if (r.ok) {
        setSelected(new Set(r.data.areas.filter((a) => a.allowed).map((a) => a.key)));
        setState({ status: "ok", data: r.data });
      } else setState({ status: "error", message: errorSentence(r) });
    });
    return () => {
      alive = false;
    };
  }, [orgId, consultantId]);

  const toggle = (key: string) => setSelected((current) => {
    const next = new Set(current);
    if (next.has(key)) next.delete(key);
    else next.add(key);
    return next;
  });

  async function save() {
    setBusy(true);
    const r = await marketingApi.updateVisibility(orgId, consultantId, [...selected]);
    setBusy(false);
    if (!r.ok) {
      setState(() => ({ status: "error", message: errorSentence(r) }));
      return;
    }
    onSaved();
    onClose();
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title={`What can ${marketerName} see?`}
      description="Choose the areas this marketer can access for this consultant. Changes apply immediately and are recorded."
      className="max-w-lg"
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
          <Button type="button" onClick={() => void save()} disabled={state.status !== "ok" || busy} data-visibility-save>
            {busy ? "Saving..." : "Save access"}
          </Button>
        </div>
      }
    >
      {state.status === "loading" && <Skeleton className="h-48" />}
      {state.status === "error" && <p role="alert" className="text-[13px] font-semibold text-danger-text">{state.message}</p>}
      {state.status === "ok" && (
        <div className="space-y-1.5" data-visibility-editor>
          {state.data.areas.map((area) => (
            <label key={area.key} className={`flex items-start gap-3 rounded-xl border border-line px-3 py-2.5 ${area.key === "PROFILE_CONTACT" ? "cursor-not-allowed bg-paper-2/30" : "cursor-pointer hover:bg-paper-2/50"}`}>
              <Check checked={selected.has(area.key)} onChange={() => toggle(area.key)} disabled={area.key === "PROFILE_CONTACT"} label={`${area.key === "PROFILE_CONTACT" ? "Always allow" : "Allow"} ${area.label}`} />
              <span className="min-w-0">
                <span className="block text-[13.5px] font-semibold text-ink">{area.label}</span>
                <span className="block text-[12px] text-muted">{area.key === "PROFILE_CONTACT" ? "Always available for assignment context" : area.standardDefault ? "Included by the standard default" : "Off by the standard default"}</span>
              </span>
            </label>
          ))}
          <p className="pt-2 text-[12px] text-muted">Profile and assignment context stay available so the marketer can identify who they are working with.</p>
        </div>
      )}
    </Dialog>
  );
}

const DEBOUNCE_MS = 250; // config-literal-ok: how long typing rests before the picker asks again (UI timing)

function useDebounced<T>(value: T, ms: number = DEBOUNCE_MS): T {
  const [v, setV] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return v;
}

export function OverCapacityNotice({ name, over, onForce, busy }: { name: string; over: OverCapacity; onForce: () => void; busy: boolean }) {
  return (
    <div role="alert" data-over-capacity className="rounded-xl border border-[var(--color-v2-amber)] bg-v2-amber-soft p-3 text-[13px] text-ink">
      <p className="font-semibold">That is over capacity.</p>
      <p className="mt-0.5">{overText(name, over.projected, over.capacity)} You can still do it, and it is recorded in the audit log.</p>
      <Button type="button" size="sm" variant="ghost" className="mt-2" onClick={onForce} disabled={busy} data-assign-anyway>
        Assign anyway
      </Button>
    </div>
  );
}

/* ── Assign Consultants ──────────────────────────────────────────────────────────── */

/**
 * Pick consultants for the selected marketer: the ones nobody carries, or (the other tab) consultants of other marketers, which
 * reassigns them. A heads-up shows before the call when the pick would go past the marketer's capacity; the API makes the final call
 * (409 OVER_CAPACITY, then "Assign anyway").
 */
export type VisibilityByConsultant = Record<number, string[]>;

export function AssignDialog({ open, onClose, orgId, marketer, onSubmit }: { open: boolean; onClose: () => void; orgId: number; marketer: Marketer | null; onSubmit: (ids: number[], allowOver: boolean, visibility: VisibilityByConsultant) => Promise<SubmitOutcome> }) {
  if (!open || !marketer) return null;
  return <AssignInner onClose={onClose} orgId={orgId} marketer={marketer} onSubmit={onSubmit} />;
}

function AssignInner({ onClose, orgId, marketer, onSubmit }: { onClose: () => void; orgId: number; marketer: Marketer; onSubmit: (ids: number[], allowOver: boolean, visibility: VisibilityByConsultant) => Promise<SubmitOutcome> }) {
  const [scope, setScope] = useState<"unassigned" | "others">("unassigned");
  const [q, setQ] = useState("");
  const dq = useDebounced(q);
  const [list, setList] = useState<{ status: "loading" } | { status: "error"; message: string } | { status: "ok"; items: Row[] }>({ status: "loading" });
  const [picked, setPicked] = useState<Set<number>>(new Set());
  const [pickedRows, setPickedRows] = useState<Map<number, Row>>(new Map());
  const [defaultAreas, setDefaultAreas] = useState<Set<string>>(() => new Set(DEFAULT_MARKETER_VISIBILITY_KEYS));
  const [customAreas, setCustomAreas] = useState<Map<number, Set<string>>>(new Map());
  const [customizingId, setCustomizingId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [over, setOver] = useState<OverCapacity | null>(null);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    let alive = true;
    setList({ status: "loading" });
    const p = new URLSearchParams({ size: "100", sort: "name,asc" });
    if (scope === "unassigned") p.set("unassigned", "true");
    if (dq.trim().length >= 2) p.set("q", dq.trim());
    void marketingApi.consultants(orgId, p).then((r) => {
      if (!alive) return;
      if (r.ok) setList({ status: "ok", items: r.data.items.filter((x) => x.marketer?.memberId !== marketer.memberId) });
      else setList({ status: "error", message: errorSentence(r) });
    });
    return () => {
      alive = false;
    };
  }, [orgId, scope, dq, marketer.memberId, tick]);

  const items = list.status === "ok" ? list.items : [];
  const toggle = (row: Row) => {
    const selected = picked.has(row.consultantId);
    setPicked((current) => {
      const next = new Set(current);
      if (selected) next.delete(row.consultantId);
      else next.add(row.consultantId);
      return next;
    });
    if (selected) {
      setPickedRows((current) => {
        const next = new Map(current);
        next.delete(row.consultantId);
        return next;
      });
      setCustomAreas((current) => {
        const next = new Map(current);
        next.delete(row.consultantId);
        return next;
      });
      setCustomizingId((current) => (current === row.consultantId ? null : current));
    } else {
      setPickedRows((current) => new Map(current).set(row.consultantId, row));
    }
  };
  const projected = marketer.assigned + picked.size;
  const warn = picked.size > 0 && projected > marketer.capacity;

  const areaSetFor = (id: number) => customAreas.get(id) ?? defaultAreas;
  const toggleArea = (id: number | null, key: string) => {
    if (key === "PROFILE_CONTACT") return;
    if (id == null) {
      setDefaultAreas((current) => {
        const next = new Set(current);
        if (next.has(key)) next.delete(key);
        else next.add(key);
        return next;
      });
      return;
    }
    setCustomAreas((current) => {
      const next = new Map(current);
      const areas = new Set(next.get(id) ?? defaultAreas);
      if (areas.has(key)) areas.delete(key);
      else areas.add(key);
      areas.add("PROFILE_CONTACT");
      next.set(id, areas);
      return next;
    });
  };

  const visibility = [...picked].reduce<VisibilityByConsultant>((out, id) => {
    out[id] = [...areaSetFor(id)];
    return out;
  }, {});

  async function submit(force: boolean) {
    setBusy(true);
    setError(null);
    const r = await onSubmit([...picked], force, visibility);
    setBusy(false);
    if (r.ok) onClose();
    else if (r.over) setOver(r.over);
    else setError(r.error);
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title={`Assign consultants to ${marketer.name}`}
      description={`${marketer.assigned} of ${marketer.capacity} consultants today.`}
      className="max-w-xl"
      footer={
        <div className="flex w-full flex-wrap items-center justify-between gap-2">
          <span className="text-[13px] text-muted" aria-live="polite" data-picked-count>
            {picked.size} selected
          </span>
          <div className="flex gap-2">
            <Button type="button" variant="ghost" onClick={onClose}>
              Cancel
            </Button>
            <Button type="button" onClick={() => void submit(false)} disabled={picked.size === 0 || busy} data-assign-submit>
              {busy ? "Assigning..." : `Assign ${picked.size || ""} ${picked.size === 1 ? "consultant" : "consultants"}`.replace("  ", " ")}
            </Button>
          </div>
        </div>
      }
    >
      <div className="flex flex-wrap gap-2">
        <div className="w-full sm:w-52">
          <Select
            aria-label="Pick from"
            value={scope}
            onChange={(v) => {
              setScope(v as "unassigned" | "others");
              setPicked(new Set());
              setPickedRows(new Map());
              setCustomAreas(new Map());
              setCustomizingId(null);
            }}
            options={[
              { value: "unassigned", label: "Unassigned consultants" },
              { value: "others", label: "Other marketers' consultants" },
            ]}
          />
        </div>
        <Input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search by name or skill..." aria-label="Search consultants to assign" className="min-w-0 flex-1" />
      </div>
      {scope === "others" && <p className="mt-2 text-[12.5px] text-muted">These consultants move to {marketer.name}. You can undo it right after.</p>}

      <div className="mt-3 max-h-[46vh] overflow-y-auto rounded-xl border border-line" data-assign-list>
        {list.status === "loading" && <Skeleton className="m-3 h-40" />}
        {list.status === "error" && <ErrorState what="the consultants" description={list.message} onRetry={() => setTick((n) => n + 1)} />}
        {list.status === "ok" && items.length === 0 && (
          <EmptyState variant="inline" title={scope === "unassigned" ? "Everyone has a marketer" : "No consultants to move"} description={scope === "unassigned" ? "There is nobody waiting for a marketer." : "Try another search."} />
        )}
        {items.length > 0 && (
          <ul className="divide-y divide-line/60">
            {items.map((r) => (
              <li key={r.consultantId}>
                <label className="flex min-h-12 cursor-pointer items-center gap-3 px-3 py-2 hover:bg-paper-2/50">
                  <Check checked={picked.has(r.consultantId)} onChange={() => toggle(r)} label={`Select ${r.name}`} />
                  <MemberAvatar name={r.name} size={30} />
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-[13.5px] font-semibold text-ink">{r.name}</span>
                    <span className="block truncate text-[12px] text-muted">{r.jobTitle ?? ""}{r.marketer ? ` · now with ${r.marketer.name}` : ""}</span>
                  </span>
                  {r.priority && <PriorityPill priority={r.priority} />}
                </label>
              </li>
            ))}
          </ul>
        )}
      </div>

      {picked.size > 0 && (
        <section className="mt-3 rounded-xl border border-line bg-paper-2/30 p-3" data-assign-visibility>
          <div className="flex items-start justify-between gap-3">
            <div>
              <h3 className="text-[13.5px] font-semibold text-ink">Access for these consultants</h3>
              <p className="mt-0.5 text-[12px] text-muted">The standard areas are pre-selected for everyone. Customize a consultant when this assignment needs a different view.</p>
            </div>
            <span className="shrink-0 text-[12px] font-semibold text-muted">Access applies to {picked.size}</span>
          </div>
          <div className="mt-3 space-y-1.5" data-assign-default-areas>
            {MARKETER_VISIBILITY_AREAS.map((area) => (
              <label key={area.key} className={`flex items-center gap-2 rounded-lg px-2 py-1.5 ${area.key === "PROFILE_CONTACT" ? "cursor-not-allowed bg-paper-2/40" : "cursor-pointer hover:bg-paper-2/50"}`}>
                <Check checked={defaultAreas.has(area.key)} onChange={() => toggleArea(null, area.key)} disabled={area.key === "PROFILE_CONTACT"} label={`${area.key === "PROFILE_CONTACT" ? "Always allow" : "Apply by default"} ${area.label}`} />
                <span className="text-[12.5px] text-ink">{area.label}</span>
              </label>
            ))}
          </div>
          <div className="mt-3 border-t border-line/70 pt-2.5" data-assign-customers>
            <p className="mb-1.5 text-[12px] font-semibold uppercase tracking-[0.08em] text-muted">Per-consultant override</p>
            {[...picked].map((id) => {
              const row = pickedRows.get(id);
              const custom = customAreas.has(id);
              return (
                <div key={id} className="rounded-lg px-2 py-1.5 hover:bg-paper-2/50">
                  <div className="flex items-center gap-2">
                    <span className="min-w-0 flex-1 truncate text-[12.5px] font-semibold text-ink">{row?.name ?? `Consultant ${id}`}</span>
                    <span className="text-[11.5px] text-muted">{custom ? "Customized" : "Standard default"}</span>
                    <Button type="button" size="sm" variant="ghost" onClick={() => setCustomizingId((current) => (current === id ? null : id))}>
                      {customizingId === id ? "Close" : "Customize"}
                    </Button>
                  </div>
                  {customizingId === id && (
                    <div className="mt-2 space-y-1 border-l-2 border-accent pl-3" data-assign-customizer={id}>
                      {MARKETER_VISIBILITY_AREAS.map((area) => (
                        <label key={area.key} className={`flex items-center gap-2 rounded-lg px-2 py-1 ${area.key === "PROFILE_CONTACT" ? "cursor-not-allowed bg-paper-2/40" : "cursor-pointer hover:bg-paper-2/50"}`}>
                          <Check checked={areaSetFor(id).has(area.key)} onChange={() => toggleArea(id, area.key)} disabled={area.key === "PROFILE_CONTACT"} label={`${area.key === "PROFILE_CONTACT" ? "Always allow" : "Allow"} ${area.label}`} />
                          <span className="text-[12.5px] text-ink">{area.label}</span>
                        </label>
                      ))}
                      <button type="button" className="pt-1 text-[12px] font-semibold text-accent hover:underline" onClick={() => setCustomAreas((current) => { const next = new Map(current); next.delete(id); return next; })}>
                        Use standard default
                      </button>
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </section>
      )}

      {warn && !over && (
        <p role="status" data-capacity-warning className="mt-3 rounded-lg bg-v2-amber-soft px-3 py-2 text-[12.5px] text-ink">
          Heads up: {overText(marketer.name, projected, marketer.capacity)}
        </p>
      )}
      {over && <div className="mt-3"><OverCapacityNotice name={marketer.name} over={over} busy={busy} onForce={() => void submit(true)} /></div>}
      {error && (
        <p role="alert" className="mt-3 text-[13px] font-semibold text-danger-text">
          {error}
        </p>
      )}
    </Dialog>
  );
}

/* ── pick one marketer (reassign / backup) ───────────────────────────────────────── */

/**
 * "Reassign to..." and "Set backup marketer...": a short list of marketers, one choice. `count` consultants are being moved, so the card
 * shows how full each marketer would be; a paused marketer and the excluded ones are not offered.
 */
export function MarketerPickerDialog({
  open,
  onClose,
  title,
  description,
  confirmLabel,
  marketers,
  excludeIds = [],
  count,
  checkCapacity,
  onSubmit,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  description?: string;
  confirmLabel: string;
  marketers: Marketer[];
  excludeIds?: number[];
  count: number;
  /** True for a reassign (the pick takes the consultants); a backup takes none. */
  checkCapacity: boolean;
  onSubmit: (marketerId: number, allowOver: boolean) => Promise<SubmitOutcome>;
}) {
  if (!open) return null;
  return <PickerInner onClose={onClose} title={title} description={description} confirmLabel={confirmLabel} marketers={marketers} excludeIds={excludeIds} count={count} checkCapacity={checkCapacity} onSubmit={onSubmit} />;
}

function PickerInner({ onClose, title, description, confirmLabel, marketers, excludeIds, count, checkCapacity, onSubmit }: Omit<Parameters<typeof MarketerPickerDialog>[0], "open">) {
  const options = marketers.filter((m) => m.status === "ACTIVE" && !(excludeIds ?? []).includes(m.memberId));
  const [pick, setPick] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [over, setOver] = useState<OverCapacity | null>(null);
  const chosen = options.find((m) => m.memberId === pick) ?? null;

  async function submit(force: boolean) {
    if (!chosen) return;
    setBusy(true);
    setError(null);
    const r = await onSubmit(chosen.memberId, force);
    setBusy(false);
    if (r.ok) onClose();
    else if (r.over) setOver(r.over);
    else setError(r.error);
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title={title}
      description={description}
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button type="button" variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button type="button" onClick={() => void submit(false)} disabled={!chosen || busy} data-picker-submit>
            {busy ? "Working..." : confirmLabel}
          </Button>
        </div>
      }
    >
      {options.length === 0 ? (
        <EmptyState variant="inline" title="No other marketer is available" description="Add a marketer, or resume a paused one." />
      ) : (
        <ul className="max-h-[50vh] space-y-1.5 overflow-y-auto" role="radiogroup" aria-label="Marketers">
          {options.map((m) => {
            const after = m.assigned + (checkCapacity ? count : 0);
            return (
              <li key={m.memberId}>
                <label className={`flex min-h-12 cursor-pointer items-center gap-3 rounded-xl border px-3 py-2 ${pick === m.memberId ? "border-accent bg-accent-soft/50" : "border-line hover:bg-paper-2/50"}`}>
                  <input type="radio" name="marketer" value={m.memberId} checked={pick === m.memberId} onChange={() => { setPick(m.memberId); setOver(null); setError(null); }} className="h-4 w-4 accent-[var(--brand-primary,var(--color-accent))]" aria-label={`${m.name}, ${m.assigned} of ${m.capacity}`} />
                  <MemberAvatar name={m.name} size={32} />
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-[13.5px] font-semibold text-ink">{m.name}</span>
                    <span className="block truncate text-[12px] text-muted">{m.title ?? "Marketing"}</span>
                  </span>
                  <span className={`text-[12px] font-semibold tabular-nums ${checkCapacity && after > m.capacity ? "text-danger-text" : "text-muted"}`}>
                    {checkCapacity && count > 0 ? `${after} / ${m.capacity}` : `${m.assigned} / ${m.capacity}`}
                  </span>
                </label>
              </li>
            );
          })}
        </ul>
      )}
      {over && chosen && <div className="mt-3"><OverCapacityNotice name={chosen.name} over={over} busy={busy} onForce={() => void submit(true)} /></div>}
      {error && (
        <p role="alert" className="mt-3 text-[13px] font-semibold text-danger-text">
          {error}
        </p>
      )}
    </Dialog>
  );
}

/* ── Add Marketer ────────────────────────────────────────────────────────────────── */

/** Promote an existing active member who holds a marketing role. No account is created here: people join through Invitations. */
export function AddMarketerDialog({ open, onClose, orgId, inviteHref, onAdded }: { open: boolean; onClose: () => void; orgId: number; inviteHref: string | null; onAdded: (name: string) => void }) {
  if (!open) return null;
  return <AddInner onClose={onClose} orgId={orgId} inviteHref={inviteHref} onAdded={onAdded} />;
}

function AddInner({ onClose, orgId, inviteHref, onAdded }: { onClose: () => void; orgId: number; inviteHref: string | null; onAdded: (name: string) => void }) {
  const [cands, setCands] = useState<{ status: "loading" } | { status: "error"; message: string } | { status: "ok"; items: Option[] }>({ status: "loading" });
  const [pick, setPick] = useState<number | null>(null);
  const [capacity, setCapacity] = useState("20");
  const [title, setTitle] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    let alive = true;
    setCands({ status: "loading" });
    void marketingApi.candidates(orgId).then((r) => {
      if (!alive) return;
      setCands(r.ok ? { status: "ok", items: r.data.items } : { status: "error", message: errorSentence(r) });
    });
    return () => {
      alive = false;
    };
  }, [orgId, tick]);

  const cap = Number(capacity);
  const capOk = Number.isInteger(cap) && cap >= 1 && cap <= 200;

  async function submit() {
    if (pick == null || !capOk) return;
    setBusy(true);
    setError(null);
    const r = await marketingApi.addMarketer(orgId, { memberId: pick, capacity: cap, ...(title.trim() ? { title: title.trim() } : {}) });
    setBusy(false);
    if (r.ok) {
      onAdded(r.data.name);
      onClose();
    } else setError(errorSentence(r));
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title="Add a marketer"
      description="Pick a member who has a marketing role. To bring in someone new, invite them first."
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button type="button" variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button type="button" onClick={() => void submit()} disabled={pick == null || !capOk || busy} data-add-submit>
            {busy ? "Adding..." : "Add marketer"}
          </Button>
        </div>
      }
    >
      {cands.status === "loading" && <TableSkeleton count={3} columns={2} label="Loading members" />}
      {cands.status === "error" && <ErrorState what="the members" description={cands.message} onRetry={() => setTick((n) => n + 1)} />}
      {cands.status === "ok" && cands.items.length === 0 && (
        <EmptyState
          variant="inline"
          title="Nobody is waiting to be added"
          description="Every active member with a marketing role is already a marketer."
          action={inviteHref ? <a href={inviteHref} className="font-semibold text-accent-deep underline">Invite someone</a> : undefined}
        />
      )}
      {cands.status === "ok" && cands.items.length > 0 && (
        <>
          <ul className="max-h-[34vh] space-y-1.5 overflow-y-auto" role="radiogroup" aria-label="Members with a marketing role">
            {cands.items.map((c) => (
              <li key={c.id}>
                <label className={`flex min-h-12 cursor-pointer items-center gap-3 rounded-xl border px-3 py-2 ${pick === c.id ? "border-accent bg-accent-soft/50" : "border-line hover:bg-paper-2/50"}`}>
                  <input type="radio" name="candidate" checked={pick === c.id} onChange={() => setPick(c.id)} className="h-4 w-4 accent-[var(--brand-primary,var(--color-accent))]" aria-label={c.name} />
                  <MemberAvatar name={c.name} size={32} />
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-[13.5px] font-semibold text-ink">{c.name}</span>
                    {c.detail && <span className="block truncate text-[12px] text-muted">{c.detail}</span>}
                  </span>
                </label>
              </li>
            ))}
          </ul>
          <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-[8rem_1fr]">
            <label className="text-[12.5px] font-semibold text-ink-soft">
              Capacity
              <Input type="number" min={1} max={200} value={capacity} onChange={(e) => setCapacity(e.target.value)} aria-label="Capacity (most consultants at once)" className="mt-1" />
            </label>
            <label className="text-[12.5px] font-semibold text-ink-soft">
              Title (optional)
              <Input value={title} maxLength={80} onChange={(e) => setTitle(e.target.value)} placeholder="Marketing Specialist" className="mt-1" />
            </label>
          </div>
          {!capOk && <p className="mt-1 text-[12px] text-danger-text">Capacity is a whole number from 1 to 200.</p>}
        </>
      )}
      {error && (
        <p role="alert" className="mt-3 text-[13px] font-semibold text-danger-text">
          {error}
        </p>
      )}
    </Dialog>
  );
}

/* ── capacity (autosave, no Save button) ─────────────────────────────────────────── */

/** The marketer's capacity as a number box that saves when you leave it or press Enter (the toast offers Undo). */
export function CapacityDialog({ open, onClose, marketer, onSave }: { open: boolean; onClose: () => void; marketer: Marketer | null; onSave: (capacity: number) => Promise<SubmitOutcome> }) {
  if (!open || !marketer) return null;
  return <CapacityInner onClose={onClose} marketer={marketer} onSave={onSave} />;
}

function CapacityInner({ onClose, marketer, onSave }: { onClose: () => void; marketer: Marketer; onSave: (capacity: number) => Promise<SubmitOutcome> }) {
  const [value, setValue] = useState(String(marketer.capacity));
  const [state, setState] = useState<"idle" | "saving" | "saved" | "error">("idle");
  const [error, setError] = useState<string | null>(null);
  const last = useRef(marketer.capacity);
  const n = Number(value);
  const valid = Number.isInteger(n) && n >= 1 && n <= 200;

  async function commit() {
    if (!valid || n === last.current) return;
    setState("saving");
    const r = await onSave(n);
    if (r.ok) {
      last.current = n;
      setState("saved");
      setError(null);
    } else {
      setState("error");
      setError(r.ok ? null : r.error);
    }
  }

  return (
    <Dialog open onClose={onClose} title={`Capacity of ${marketer.name}`} description="The most consultants this marketer should carry at once. Going past it is allowed with a warning." footer={<Button type="button" onClick={onClose}>Done</Button>}>
      <label className="block text-[12.5px] font-semibold text-ink-soft">
        Capacity
        <Input
          type="number"
          min={1}
          max={200}
          value={value}
          onChange={(e) => { setValue(e.target.value); setState("idle"); }}
          onBlur={() => void commit()}
          onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); void commit(); } }}
          aria-label="Capacity"
          className="mt-1 w-32"
          autoFocus
        />
      </label>
      <p className="mt-2 min-h-5 text-[12.5px]" role="status" aria-live="polite" data-capacity-status>
        {state === "saving" && <span className="text-muted">Saving...</span>}
        {state === "saved" && <span className="font-semibold text-v2-green-ink">Saved</span>}
        {state === "error" && <span className="font-semibold text-danger-text">{error}</span>}
        {!valid && <span className="text-danger-text">A whole number from 1 to 200.</span>}
      </p>
      <p className="text-[12.5px] text-muted">{marketer.assigned} consultants assigned now.</p>
    </Dialog>
  );
}

/* ── workload report ─────────────────────────────────────────────────────────────── */

type ReportState = { status: "loading" } | { status: "error"; message: string } | { status: "ok"; data: WorkloadReport };

/** The workload report: one row per marketer with the load, the high-priority and paused counts, consultants with no backup, and open applications. */
export function WorkloadDialog({ open, onClose, orgId }: { open: boolean; onClose: () => void; orgId: number }) {
  if (!open) return null;
  return <WorkloadInner onClose={onClose} orgId={orgId} />;
}

function WorkloadInner({ onClose, orgId }: { onClose: () => void; orgId: number }) {
  const [state, setState] = useState<ReportState>({ status: "loading" });
  const [tick, setTick] = useState(0);
  useEffect(() => {
    let alive = true;
    setState({ status: "loading" });
    void marketingApi.workload(orgId).then((r) => {
      if (alive) setState(r.ok ? { status: "ok", data: r.data } : { status: "error", message: errorSentence(r) });
    });
    return () => {
      alive = false;
    };
  }, [orgId, tick]);
  const rows = useMemo(() => (state.status === "ok" ? state.data.items : []), [state]);
  return (
    <Dialog open onClose={onClose} title="Workload report" description="Who carries how much, right now." className="max-w-3xl" footer={<Button type="button" onClick={onClose}>Close</Button>}>
      {state.status === "loading" && <TableSkeleton count={4} columns={5} label="Loading the workload report" />}
      {state.status === "error" && <ErrorState what="the workload report" description={state.message} onRetry={() => setTick((n) => n + 1)} />}
      {state.status === "ok" && rows.length === 0 && <EmptyState variant="inline" title="No marketers yet" description="The report fills in once marketers carry consultants." />}
      {rows.length > 0 && (
        <div className="overflow-x-auto rounded-xl border border-line" data-workload-report>
          <table aria-label="Workload by marketer" className="w-full border-collapse text-left text-[13px]">
            <thead className="bg-paper-2/60 text-[11.5px] uppercase tracking-[.04em] text-muted">
              <tr>
                {["Marketer", "Load", "High priority", "Paused", "No backup", "Open applications", "Backup for"].map((h) => (
                  <th key={h} scope="col" className="px-3 py-2 font-semibold">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-line/60">
              {rows.map((r) => (
                <tr key={r.memberId}>
                  <th scope="row" className="px-3 py-2 font-semibold text-ink">
                    <span className="flex items-center gap-2">
                      <MemberAvatar name={r.name} size={26} />
                      <span>
                        {r.name}
                        {r.status === "PAUSED" && <span className="ml-1 text-[11.5px] font-normal text-muted">(paused)</span>}
                      </span>
                    </span>
                  </th>
                  <td className={`px-3 py-2 tabular-nums ${r.overloaded ? "font-bold text-danger-text" : ""}`}>
                    {r.assigned} / {r.capacity} ({r.percent}%)
                  </td>
                  <td className="px-3 py-2 tabular-nums">{r.highPriority}</td>
                  <td className="px-3 py-2 tabular-nums">{r.paused}</td>
                  <td className="px-3 py-2 tabular-nums">{r.withoutBackup}</td>
                  <td className="px-3 py-2 tabular-nums">{r.activeApps}</td>
                  <td className="px-3 py-2 tabular-nums">{r.backupFor}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Dialog>
  );
}
