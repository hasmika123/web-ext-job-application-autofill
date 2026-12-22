"use client";

import { useEffect, useState } from "react";
import { Button, ClockIcon, Input, ShieldIcon, Textarea } from "@kiwiply/ui";
import { adminFetch } from "@/lib/admin-client";
import { AdminPanel, StatusDot } from "../common";
import { SheetFrame } from "../common/ReasonSheet";

type Projection = "org-summary" | "members" | "licenses-usage" | "hostnames" | "audit-tail";

interface GrantView {
  id: number;
  orgId: number;
  adminLogin: string;
  reason: string;
  projections: Projection[];
  createdAt: string;
  expiresAt: string;
  revokedAt: string | null;
}

interface ChallengeResponse {
  mfaToken: string;
  expiresAt: string;
}

interface ProjectionResponse {
  projection: Projection;
  grantExpiresAt: string;
  data: unknown;
}

const PROJECTION_OPTIONS: { value: Projection; label: string; description: string }[] = [
  { value: "org-summary", label: "Organization summary", description: "Configuration and aggregate counts." },
  { value: "members", label: "Members", description: "Names, roles and membership status." },
  { value: "licenses-usage", label: "Licenses and usage", description: "Module licenses and usage counters." },
  { value: "hostnames", label: "Hostnames", description: "Organization addresses and certificate state." },
  { value: "audit-tail", label: "Audit tail", description: "The newest 50 tenant audit events." },
];

const projectionLabel = (value: Projection) => PROJECTION_OPTIONS.find((option) => option.value === value)?.label ?? value;

export default function BreakGlassAccessPanel({ orgId, orgName }: { orgId: number; orgName: string }) {
  const [grant, setGrant] = useState<GrantView | null>(null);
  const [requestOpen, setRequestOpen] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [now, setNow] = useState(0);

  useEffect(() => {
    let live = true;
    void (async () => {
      const result = await adminFetch<GrantView>("GET", `/orgs/${orgId}/break-glass`);
      if (!live) return;
      if (result.ok) setGrant(result.data);
      else if (result.status !== 404) setError(result.error);
      setLoading(false);
    })();
    return () => {
      live = false;
    };
  }, [orgId]);

  useEffect(() => {
    if (!grant) return;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [grant]);

  async function revoke() {
    setError(null);
    const result = await adminFetch<GrantView>("DELETE", `/orgs/${orgId}/break-glass`);
    if (result.ok) setGrant(null);
    else setError(result.error);
  }

  return (
    <>
      <AdminPanel title="Break-glass support access" description={`Open a short-lived, read-only window into ${orgName}. Every grant and projection read is written to the organization audit log.`} right={<StatusDot status={grant ? "Active" : "Locked"} tone={grant ? "green" : "slate"} />}>
        {error && <p role="alert" className="mb-3 text-[12.5px] text-danger-text">{error}</p>}
        {loading ? (
          <p className="text-[13px] text-v2-muted">Checking for an active support grant…</p>
        ) : grant ? (
          <ActiveGrant grant={grant} orgId={orgId} now={now} onRevoke={() => void revoke()} onError={setError} />
        ) : (
          <div className="flex flex-wrap items-center gap-3">
            <p className="min-w-0 flex-1 text-[13.5px] leading-snug text-ink-soft">No support grant is active. Request access only for a specific support case; the reason and selected projections are customer-visible.</p>
            <Button type="button" variant="primary" onClick={() => setRequestOpen(true)} className="min-h-11 gap-1.5 sm:min-h-0">
              <ShieldIcon size={16} /> Request access
            </Button>
          </div>
        )}
      </AdminPanel>
      <BreakGlassRequestSheet
        open={requestOpen}
        orgId={orgId}
        orgName={orgName}
        onClose={() => setRequestOpen(false)}
        onGranted={(next) => {
          setGrant(next);
          setNow(Date.now());
          setError(null);
          setRequestOpen(false);
        }}
      />
    </>
  );
}

function ActiveGrant({ grant, orgId, now, onRevoke, onError }: { grant: GrantView; orgId: number; now: number; onRevoke: () => void; onError: (message: string) => void }) {
  const [selected, setSelected] = useState<Projection>(grant.projections[0]);
  const [projection, setProjection] = useState<ProjectionResponse | null>(null);
  const [busy, setBusy] = useState(false);
  const remainingSeconds = now === 0 ? null : Math.max(0, Math.ceil((Date.parse(grant.expiresAt) - now) / 1000));
  const minutes = remainingSeconds === null ? 0 : Math.floor(remainingSeconds / 60);
  const seconds = remainingSeconds === null ? "00" : String(remainingSeconds % 60).padStart(2, "0");

  async function readProjection(value: Projection) {
    setSelected(value);
    setBusy(true);
    onError("");
    const result = await adminFetch<ProjectionResponse>("GET", `/orgs/${orgId}/break-glass/read/${value}`);
    setBusy(false);
    if (result.ok) setProjection(result.data);
    else onError(result.error);
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-3 rounded-xl border border-v2-green/30 bg-v2-green-soft px-3.5 py-3">
        <span className="grid h-9 w-9 flex-none place-items-center rounded-lg bg-paper text-v2-green"><ClockIcon size={18} /></span>
        <div className="min-w-0 flex-1">
          <p className="text-[13.5px] font-bold text-ink">Support access is active</p>
          <p className="text-[12.5px] text-ink-soft">{remainingSeconds === null ? "Starting countdown…" : remainingSeconds > 0 ? `${minutes}m ${seconds}s remaining` : "The grant has expired; refresh the page to confirm."} · Grant #{grant.id}</p>
        </div>
        <Button type="button" variant="danger" onClick={onRevoke} disabled={remainingSeconds === null || remainingSeconds === 0} className="min-h-11 sm:min-h-0">Revoke</Button>
      </div>
      <div>
        <p className="mb-2 text-[12.5px] font-semibold text-ink">Allow-listed projections</p>
        <div role="tablist" aria-label="Support projections" className="flex flex-wrap gap-2">
          {grant.projections.map((value) => (
            <button key={value} type="button" role="tab" aria-selected={selected === value} onClick={() => void readProjection(value)} disabled={busy || remainingSeconds === null || remainingSeconds === 0} className={`min-h-10 rounded-lg border px-3 text-left text-[12.5px] font-semibold ${selected === value ? "border-v2-blue bg-v2-blue-soft text-v2-blue" : "border-v2-line bg-paper text-ink-soft hover:bg-paper-2"}`}>
              {projectionLabel(value)}
            </button>
          ))}
        </div>
        <p className="mt-2 text-[12px] text-v2-muted">Selecting a projection performs one audited read in the tenant&apos;s own log.</p>
      </div>
      {projection && (
        <div className="rounded-xl border border-v2-line/70 bg-paper-2 p-3">
          <p className="mb-2 text-[12.5px] font-semibold text-ink">{projectionLabel(projection.projection)}</p>
          <pre className="max-h-72 overflow-auto whitespace-pre-wrap break-words text-[11.5px] leading-relaxed text-ink-soft">{JSON.stringify(projection.data, null, 2)}</pre>
        </div>
      )}
    </div>
  );
}

function BreakGlassRequestSheet({ open, orgId, orgName, onClose, onGranted }: { open: boolean; orgId: number; orgName: string; onClose: () => void; onGranted: (grant: GrantView) => void }) {
  const [reason, setReason] = useState("");
  const [projections, setProjections] = useState<Projection[]>([]);
  const [mfaToken, setMfaToken] = useState<string | null>(null);
  const [mfaCode, setMfaCode] = useState("");
  const [challengeExpiresAt, setChallengeExpiresAt] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function resetForm() {
    setReason("");
    setProjections([]);
    setMfaToken(null);
    setMfaCode("");
    setChallengeExpiresAt(null);
    setBusy(false);
    setError(null);
  }

  function close() {
    resetForm();
    onClose();
  }

  function toggleProjection(value: Projection) {
    setProjections((current) => (current.includes(value) ? current.filter((item) => item !== value) : [...current, value]));
  }

  async function sendChallenge() {
    if (reason.trim().length < 20 || projections.length === 0) return;
    setBusy(true);
    setError(null);
    const result = await adminFetch<ChallengeResponse>("POST", `/orgs/${orgId}/break-glass/challenge`);
    setBusy(false);
    if (!result.ok) return setError(result.error);
    setMfaToken(result.data.mfaToken);
    setChallengeExpiresAt(result.data.expiresAt);
  }

  async function grant() {
    if (!mfaToken || mfaCode.trim().length !== 6) return;
    setBusy(true);
    setError(null);
    const result = await adminFetch<GrantView>("POST", `/orgs/${orgId}/break-glass`, { reason: reason.trim(), projections, mfaToken, mfaCode: mfaCode.trim() });
    setBusy(false);
    if (!result.ok) return setError(result.error);
    resetForm();
    onGranted(result.data);
  }

  const readyForChallenge = reason.trim().length >= 20 && projections.length > 0 && !busy;
  const readyForGrant = mfaToken !== null && /^\d{6}$/.test(mfaCode.trim()) && !busy;
  return (
    <SheetFrame id="break-glass-request-sheet" open={open} onClose={close} title="Request break-glass access">
      <div className="space-y-3">
        <p className="text-[13.5px] leading-relaxed text-ink">This opens a short-lived, read-only support window into <strong>{orgName}</strong>. The customer sees the reason, the selected projections and every read in their audit log.</p>
        <div>
          <label htmlFor="break-glass-reason" className="mb-1 block text-[12.5px] font-semibold text-ink">Reason (20+ characters)</label>
          <Textarea id="break-glass-reason" rows={3} maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} placeholder="e.g. Investigate the customer-visible authentication failure in ticket #4821" disabled={mfaToken !== null} />
          <p className="mt-1 text-[12px] text-v2-muted">{reason.trim().length}/500. This is stored with the grant.</p>
        </div>
        <fieldset disabled={mfaToken !== null}>
          <legend className="mb-2 text-[12.5px] font-semibold text-ink">Choose the minimum projections needed</legend>
          <div className="space-y-2">
            {PROJECTION_OPTIONS.map((option) => (
              <label key={option.value} className="flex cursor-pointer items-start gap-2.5 rounded-lg border border-v2-line/70 p-2.5 has-[:checked]:border-v2-blue has-[:checked]:bg-v2-blue-soft">
                <input type="checkbox" checked={projections.includes(option.value)} onChange={() => toggleProjection(option.value)} className="mt-0.5 h-4 w-4 accent-v2-blue" />
                <span className="min-w-0"><span className="block text-[13px] font-semibold text-ink">{option.label}</span><span className="block text-[12px] text-ink-soft">{option.description}</span></span>
              </label>
            ))}
          </div>
        </fieldset>
        {mfaToken && (
          <div>
            <label htmlFor="break-glass-code" className="mb-1 block text-[12.5px] font-semibold text-ink">Step-up MFA code</label>
            <Input id="break-glass-code" inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={mfaCode} onChange={(event) => setMfaCode(event.target.value.replace(/\D/g, "").slice(0, 6))} placeholder="6-digit code" />
            <p className="mt-1 text-[12px] text-v2-muted">The code is purpose-bound to support access and expires at {challengeExpiresAt?.replace("T", " ").replace("Z", " UTC")}.</p>
          </div>
        )}
        {error && <p role="alert" className="text-[12.5px] text-danger-text">{error}</p>}
        <div className="flex flex-wrap items-center justify-end gap-2 pt-1">
          <Button type="button" variant="ghost" onClick={close} disabled={busy} className="min-h-11 sm:min-h-0">Cancel</Button>
          {mfaToken ? (
            <Button type="button" variant="primary" onClick={() => void grant()} disabled={!readyForGrant} className="min-h-11 sm:min-h-0">{busy ? "Opening…" : "Open support access"}</Button>
          ) : (
            <Button type="button" variant="primary" onClick={() => void sendChallenge()} disabled={!readyForChallenge} className="min-h-11 sm:min-h-0">{busy ? "Sending…" : "Send step-up code"}</Button>
          )}
        </div>
      </div>
    </SheetFrame>
  );
}
