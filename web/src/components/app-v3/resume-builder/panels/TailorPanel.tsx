"use client";

import { useEffect, useMemo, useState } from "react";
import { Spinner } from "@kiwiply/ui";
import { Field, Input } from "@/components/ui";
import { buttonVariants } from "@/components/ui/Button";
import { asListPage, statusLabel, type Application } from "@/lib/applications";
import { cn } from "@/lib/cn";

type Change = { ref: string; section: string; before: string; after: string };
type Proposal = { proposalId: number; resumeId: number; label: string; changes: Change[]; suggestions: string[] };

export interface TailorPanelProps {
  resumeId: number;
  resumeLabel: string;
  open?: boolean;
  onCreated: (resumeId: number) => void;
}

/**
 * Tailor to Job (DESIGN 10.3.4): choose one of the user's tracked applications, review the
 * server-checked changes, and save the selection as a new resume. The source resume is never
 * edited in this panel; the apply endpoint rebuilds the new resume from the stored proposal.
 */
export default function TailorPanel({ resumeId, resumeLabel, open = true, onCreated }: TailorPanelProps) {
  const [applications, setApplications] = useState<Application[]>([]);
  const [applicationsState, setApplicationsState] = useState<"idle" | "loading" | "ready" | "error">("idle");
  const [applicationsError, setApplicationsError] = useState<string | null>(null);
  const [reloadApplications, setReloadApplications] = useState(0);
  const [query, setQuery] = useState("");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [proposal, setProposal] = useState<Proposal | null>(null);
  const [keep, setKeep] = useState<Set<string>>(new Set());
  const [label, setLabel] = useState("");
  const [generating, setGenerating] = useState(false);
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    let live = true;
    void Promise.resolve()
      .then(async () => {
        if (!live) return;
        setApplicationsState("loading");
        setApplicationsError(null);
        const response = await fetch("/api/applications?size=50&archived=false");
        const body = await response.json().catch(() => null);
        if (!response.ok) throw new Error(typeof body?.error === "string" ? body.error : "Couldn't load tracked applications.");
        return asListPage(body).items;
      })
      .then((items) => {
        if (!items) return;
        if (!live) return;
        setApplications(items.filter((application) => !application.archived));
        setApplicationsState("ready");
      })
      .catch((error: unknown) => {
        if (!live) return;
        setApplicationsError(error instanceof Error ? error.message : "Couldn't load tracked applications.");
        setApplicationsState("error");
      });
    return () => {
      live = false;
    };
  }, [open, reloadApplications]);

  const selected = applications.find((application) => application.id === selectedId) ?? null;
  const visibleApplications = useMemo(() => {
    const needle = query.trim().toLowerCase();
    if (!needle) return applications;
    return applications.filter((application) => `${application.company} ${application.roleTitle}`.toLowerCase().includes(needle));
  }, [applications, query]);

  function selectApplication(application: Application) {
    setSelectedId(application.id);
    setProposal(null);
    setKeep(new Set());
    setNotice(null);
    setLabel(`${resumeLabel} — ${application.company || "tailored"}`);
  }

  async function generate() {
    if (!selected || !selected.jobDescription?.trim()) return;
    setGenerating(true);
    setProposal(null);
    setKeep(new Set());
    setNotice(null);
    try {
      const response = await fetch(`/api/applications/${selected.id}/tailor`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ resumeId }),
      });
      const body = await response.json().catch(() => ({}));
      // config-literal-ok: HTTP 402 is the existing tailoring API's payment-required response.
      if (response.status === 402) {
        setNotice("Tailoring a resume is part of Pro.");
      } else if (!response.ok) {
        setNotice(typeof body.error === "string" ? body.error : "Couldn't tailor the resume right now. Please try again.");
      } else if (body.proposal && Array.isArray(body.proposal.changes) && body.proposal.changes.length > 0) {
        const nextProposal: Proposal = {
          proposalId: body.proposal.proposalId,
          resumeId: body.proposal.resumeId,
          label: typeof body.proposal.label === "string" ? body.proposal.label : label,
          changes: body.proposal.changes,
          suggestions: Array.isArray(body.proposal.suggestions) ? body.proposal.suggestions.filter((value: unknown): value is string => typeof value === "string") : [],
        };
        setProposal(nextProposal);
        setKeep(new Set(nextProposal.changes.map((change) => change.ref)));
        setLabel(nextProposal.label || `${resumeLabel} — ${selected.company || "tailored"}`);
      } else if (body.nothingToChange) {
        setNotice("This resume already reads well for this job — nothing worth rewording.");
      } else if (body.quotaExceeded) {
        setNotice("You've used your Kiwiply AI for now. Please try again when your plan resets.");
      } else if (body.noJobDescription) {
        setNotice("This job's description is too short to tailor to. Add the full description in the application tracker.");
      } else {
        setNotice("Couldn't tailor the resume right now. Please try again.");
      }
    } catch {
      setNotice("Something went wrong. Please try again.");
    } finally {
      setGenerating(false);
    }
  }

  function toggle(ref: string) {
    setKeep((current) => {
      const next = new Set(current);
      if (next.has(ref)) next.delete(ref);
      else next.add(ref);
      return next;
      });
  }

  async function save() {
    if (!proposal || !selected || !keep.size) return;
    setSaving(true);
    setNotice(null);
    try {
      const response = await fetch(`/api/tailor/${proposal.proposalId}/apply`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ keep: [...keep], label, applicationId: selected.id }),
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        setNotice(typeof body.error === "string" ? body.error : "Couldn't save the new resume.");
        return;
      }
      if (typeof body.resumeId !== "number" || !Number.isInteger(body.resumeId) || body.resumeId <= 0) {
        setNotice("The tailored resume was saved, but its new editor link was missing. Open it from My Resumes.");
        return;
      }
      onCreated(body.resumeId);
    } catch {
      setNotice("Something went wrong while saving.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <div data-panel="tailor" className="flex flex-col gap-4">
      <p className="text-[12.5px] leading-snug text-muted">
        Choose a tracked application, review what Kiwiply wants to reword, and save the kept changes as a new resume. Your current resume stays unchanged.
      </p>

      <section aria-labelledby="tailor-applications-heading" className="flex flex-col gap-2">
        <div className="flex items-center justify-between gap-2">
          <h2 id="tailor-applications-heading" className="text-[13px] font-semibold text-ink">Tracked applications</h2>
          <span className="text-[11px] text-muted">{applications.length} available</span>
        </div>
        <Field label="Find an application" htmlFor="tailor-application-search" className="mb-0">
          <Input id="tailor-application-search" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Company or role" />
        </Field>

        {applicationsState === "loading" && (
          <div className="flex items-center gap-2 rounded-[var(--radius)] border border-line bg-paper-2/50 p-3 text-[12.5px] text-muted">
            <Spinner className="h-4 w-4" /> Loading your applications…
          </div>
        )}
        {applicationsState === "error" && (
          <div className="rounded-[var(--radius)] border border-danger-border bg-danger-soft/30 p-3 text-[12.5px] text-danger-text">
            <p>{applicationsError ?? "Couldn't load tracked applications."}</p>
            <button type="button" className={cn(buttonVariants("ghost", "sm"), "mt-2")} onClick={() => setReloadApplications((current) => current + 1)}>
              Try again
            </button>
          </div>
        )}
        {applicationsState === "ready" && visibleApplications.length === 0 && (
          <p className="rounded-[var(--radius)] border border-line bg-paper-2/50 p-3 text-[12.5px] text-muted">
            {applications.length === 0 ? "No tracked applications yet. Add one in Applications first." : "No applications match that search."}
          </p>
        )}
        {visibleApplications.length > 0 && (
          <ul aria-label="Tracked applications" className="flex max-h-56 flex-col gap-2 overflow-y-auto pr-1">
            {visibleApplications.map((application) => {
              const active = application.id === selectedId;
              const hasDescription = Boolean(application.jobDescription?.trim());
              return (
                <li key={application.id}>
                  <button
                    type="button"
                    aria-pressed={active}
                    onClick={() => selectApplication(application)}
                    className={cn(
                      "w-full rounded-[var(--radius)] border p-3 text-left transition-colors",
                      active ? "border-accent bg-accent-soft/30" : "border-line bg-paper-2/40 hover:border-accent/60",
                    )}
                  >
                    <span className="flex items-start justify-between gap-2">
                      <span className="min-w-0">
                        <span className="block truncate text-[13.5px] font-semibold text-ink">{application.company || "Unnamed company"}</span>
                        <span className="mt-0.5 block truncate text-[12.5px] text-ink-soft">{application.roleTitle || "Untitled role"}</span>
                      </span>
                      <span className="flex-none text-[11px] text-muted">{statusLabel(application.status)}</span>
                    </span>
                    {!hasDescription && <span className="mt-2 block text-[11.5px] text-muted">Full job description needed</span>}
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      </section>

      {selected && (
        <section aria-labelledby="tailor-selected-heading" className="rounded-[var(--radius)] border border-line bg-paper-2/40 p-3">
          <h2 id="tailor-selected-heading" className="text-[13px] font-semibold text-ink">{selected.roleTitle || "Selected application"}</h2>
          <p className="mt-0.5 text-[12.5px] text-muted">{selected.company || "Unnamed company"}</p>
          {!selected.jobDescription?.trim() && <p className="mt-2 text-[12px] text-ink-soft">Add the full job description to this application before tailoring.</p>}
          <button
            type="button"
            className={cn(buttonVariants("accent", "sm"), "mt-3 disabled:opacity-50")}
            onClick={() => void generate()}
            disabled={generating || !selected.jobDescription?.trim()}
          >
            {generating ? "Reading the job and resume…" : "Generate tailored changes"}
          </button>
        </section>
      )}

      {notice && <p role="alert" className="rounded-[var(--radius)] border border-line bg-paper-2/60 p-3 text-[12.5px] text-ink-soft">{notice}</p>}

      {proposal && (
        <section aria-labelledby="tailor-review-heading" className="flex flex-col gap-3">
          <div>
            <h2 id="tailor-review-heading" className="text-[13px] font-semibold text-ink">Review tailored changes</h2>
            <p className="mt-1 text-[12px] text-muted">Keep only changes you want. Kiwiply never adds the optional suggestions automatically.</p>
          </div>
          <ul aria-label="Proposed changes" className="flex flex-col gap-2.5">
            {proposal.changes.map((change) => {
              const checked = keep.has(change.ref);
              return (
                <li key={change.ref} className={cn("rounded-[var(--radius)] border p-3", checked ? "border-accent bg-accent-soft/30" : "border-line")}>
                  <label className="flex cursor-pointer items-start gap-2.5">
                    <input type="checkbox" checked={checked} onChange={() => toggle(change.ref)} className="mt-1 h-4 w-4 flex-none accent-[var(--color-accent)]" />
                    <span className="min-w-0 flex-1">
                      <span className="block text-[11px] font-bold uppercase tracking-[.08em] text-muted">{change.section}</span>
                      <span className="mt-1 block text-[12.5px] text-muted line-through">{change.before}</span>
                      <span className="mt-0.5 block text-[13.5px] text-ink">{change.after}</span>
                    </span>
                  </label>
                </li>
              );
            })}
          </ul>
          {proposal.suggestions.length > 0 && (
            <p className="rounded-[var(--radius)] bg-paper-2/60 p-3 text-[12.5px] text-ink-soft">
              <span className="font-semibold text-ink">Only if true, consider adding:</span> {proposal.suggestions.join(", ")}.
            </p>
          )}
          <Field label="Name for the new resume" htmlFor="tailor-new-label" className="mb-0">
            <Input id="tailor-new-label" value={label} maxLength={200} onChange={(event) => setLabel(event.target.value)} /> {/* config-literal-ok: the API's resume-name limit, mirrored for the field */}
          </Field>
          <button type="button" className={cn(buttonVariants("accent", "sm"), "disabled:opacity-50")} onClick={() => void save()} disabled={saving || !keep.size}>
            {saving ? "Saving new resume…" : `Save as new resume (${keep.size})`}
          </button>
          <p className="text-[12px] text-muted">The original resume stays unchanged. The new resume opens in this builder after it is saved.</p>
        </section>
      )}
    </div>
  );
}
