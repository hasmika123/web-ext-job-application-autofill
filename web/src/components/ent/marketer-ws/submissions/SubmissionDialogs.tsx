"use client";

import { useEffect, useState } from "react";
import { Button, Dialog, Input, Select, Skeleton } from "@kiwiply/ui";
import {
  createSubmission, dateText, fetchOptions, fetchResumeOptions, fetchSubmission, shortDate,
  type SubmissionDetail, type SubmissionOptions, type SubmissionResumeOptions, type SubmissionRow,
} from "@/lib/ent/marketer-ws/submissions";
import { DUPLICATE_WARNING, plainRefusal } from "@/lib/ent/marketer-ws/duplicate";
import { DuplicateNotice, useDuplicateAsk } from "../DuplicateConfirm";
import { ApprovalChip, StatusChip } from "./SubmissionParts";

/**
 * The three dialogs of the board. E1: "New Submission" creates a DRAFT record (nothing is sent to a client; the consultant approves and
 * submits), the detail dialog only reads, and the withdraw confirmation removes a draft from the board.
 */

export function NewSubmissionDialog({ orgId, open, onClose, onCreated }: { orgId: number; open: boolean; onClose: () => void; onCreated: (row: SubmissionRow) => void }) {
  const [options, setOptions] = useState<SubmissionOptions | null>(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [consultantId, setConsultantId] = useState("");
  const [jobId, setJobId] = useState("");
  const [resumeId, setResumeId] = useState("");
  const [resumeChoices, setResumeChoices] = useState<SubmissionResumeOptions | null>(null);
  const [resumeLoading, setResumeLoading] = useState(false);
  const [note, setNote] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const dup = useDuplicateAsk();
  const resetDup = dup.reset;

  useEffect(() => {
    if (!open) return;
    const ctl = new AbortController();
    const t = setTimeout(() => {
      setLoading(true);
      setFailed(false);
      setError(null);
      setConsultantId("");
      setJobId("");
      setResumeId("");
      setResumeChoices(null);
      setResumeLoading(false);
      setNote("");
      resetDup();
      void fetchOptions(orgId, ctl.signal).then((o) => {
        if (ctl.signal.aborted) return;
        setOptions(o);
        setFailed(o === null);
        setLoading(false);
      });
    }, 0);
    return () => {
      clearTimeout(t);
      ctl.abort();
    };
  }, [open, orgId, resetDup]);

  useEffect(() => {
    if (!open || !consultantId || !jobId) {
      return;
    }
    const ctl = new AbortController();
    const t = setTimeout(() => {
      setResumeLoading(true);
      void fetchResumeOptions(orgId, Number(consultantId), Number(jobId), ctl.signal).then((o) => {
        if (ctl.signal.aborted) return;
        setResumeChoices(o);
        setResumeId(o?.defaultResumeId == null ? "" : String(o.defaultResumeId));
        setResumeLoading(false);
      });
    }, 0);
    return () => {
      clearTimeout(t);
      ctl.abort();
    };
  }, [open, orgId, consultantId, jobId]);

  const submit = async () => {
    if (!consultantId || !jobId || !resumeId || saving) return;
    setSaving(true);
    setError(null);
    const r = await createSubmission(orgId, { consultantId: Number(consultantId), requirementId: Number(jobId), resumeId: Number(resumeId), ...(note.trim() ? { note: note.trim() } : {}) }, dup.confirm);
    setSaving(false);
    if (r.ok) onCreated(r.data);
    else if (r.code === DUPLICATE_WARNING) dup.ask({ code: r.code, error: plainRefusal(r), findings: r.findings }); // ask for a reason, then create the draft anyway
    else {
      dup.reset();
      setError(plainRefusal(r)); // a block or the open limit: a plain sentence, nothing to confirm
    }
  };

  return (
    <Dialog
      open={open}
      onClose={onClose}
      title="New submission"
      description="Prepare a profile package for a job. This creates a draft record; nothing is sent to the client. Ask the consultant to approve it, then record what happens."
      footer={
        <>
          <Button variant="ghost" size="sm" onClick={onClose}>
            Cancel
          </Button>
          <Button variant="accent" size="sm" disabled={!consultantId || !jobId || !resumeId || saving || dup.needsReason} onClick={() => void submit()}>
            {saving ? "Creating…" : dup.dup ? "Create draft anyway" : "Create draft"}
          </Button>
        </>
      }
    >
      {loading ? (
        <div aria-busy="true" className="flex flex-col gap-3">
          <Skeleton className="h-10 w-full" />
          <Skeleton className="h-10 w-full" />
        </div>
      ) : failed || !options ? (
        <p className="text-[13.5px] text-muted">The consultants and jobs didn&apos;t load. Close this and try again.</p>
      ) : options.consultants.length === 0 ? (
        <p className="text-[13.5px] text-muted">No consultants are assigned to you yet.</p>
      ) : (
        <div className="flex flex-col gap-3">
          <label className="flex flex-col gap-1 text-[13px] font-semibold text-ink-soft">
            Consultant
            <Select
              aria-label="Consultant"
              placeholder="Choose a consultant"
              value={consultantId}
              onChange={(v) => {
                setConsultantId(v);
                setResumeId("");
                setResumeChoices(null);
                setResumeLoading(false);
                dup.reset(); // a warning belongs to one consultant and job
              }}
              options={options.consultants.map((c) => ({ value: String(c.id), label: c.role ? `${c.name} - ${c.role}` : c.name }))}
            />
          </label>
          <label className="flex flex-col gap-1 text-[13px] font-semibold text-ink-soft">
            Job
            <Select
              aria-label="Job"
              placeholder={options.jobs.length ? "Choose an open job" : "No open jobs"}
              value={jobId}
              onChange={(v) => {
                setJobId(v);
                setResumeId("");
                setResumeChoices(null);
                setResumeLoading(false);
                dup.reset();
              }}
              options={options.jobs.map((j) => ({ value: String(j.id), label: `${j.title} - ${j.client} (${j.code})` }))}
            />
          </label>
          {consultantId && jobId ? (
            resumeLoading ? (
              <Skeleton aria-label="Loading approved resumes" className="h-10 w-full" />
            ) : resumeChoices?.resumes.length ? (
              <label className="flex flex-col gap-1 text-[13px] font-semibold text-ink-soft">
                Resume for this submission
                <Select
                  aria-label="Resume"
                  placeholder="Choose an approved resume"
                  value={resumeId}
                  onChange={setResumeId}
                  options={resumeChoices.resumes.map((r) => ({
                    value: String(r.id),
                    label: `${r.name} (${r.version})${r.pinned ? " - Pinned to this job" : r.primary ? " - Primary" : ""}`,
                  }))}
                />
                <span className="text-[12px] font-normal text-muted">Only approved, current resume versions can be recorded for a client package.</span>
              </label>
            ) : (
              <p className="text-[13.5px] text-muted">
                {resumeChoices === null ? "The approved resumes didn't load. Close this and try again." : "No approved resumes are available for this consultant."}
              </p>
            )
          ) : null}
          <label className="flex flex-col gap-1 text-[13px] font-semibold text-ink-soft">
            Note (optional)
            <Input aria-label="Note" maxLength={300} value={note} onChange={(e) => setNote(e.target.value)} placeholder="Why this consultant fits" />
          </label>
        </div>
      )}
      {dup.dup ? <DuplicateNotice message={dup.dup.message} findings={dup.dup.findings} reason={dup.reason} onReason={dup.setReason} idBase="sub-duplicate" /> : null}
      {error ? (
        <p role="alert" data-form-error className="mt-3 text-[13px] font-semibold text-v2-danger-text">
          {error}
        </p>
      ) : null}
    </Dialog>
  );
}

const EVENT_TEXT: Record<string, string> = {
  CREATED: "Draft prepared",
  APPROVAL_REQUESTED: "Sent for approval",
  APPROVAL_DECIDED: "Approval decision recorded",
  STATUS_RECORDED: "Status recorded",
  WITHDRAWN: "Draft withdrawn",
};
const pretty = (v: string | null) => (v ? v.toLowerCase().replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase()) : "");

export function SubmissionDetailDialog({ orgId, row, onClose }: { orgId: number; row: SubmissionRow | null; onClose: () => void }) {
  const [detail, setDetail] = useState<SubmissionDetail | null>(null);
  const [state, setState] = useState<"loading" | "ready" | "failed">("loading");
  const id = row?.id ?? null;

  useEffect(() => {
    if (id === null) return;
    const ctl = new AbortController();
    const t = setTimeout(() => {
      setState("loading");
      setDetail(null);
      void fetchSubmission(orgId, id, ctl.signal).then((d) => {
        if (ctl.signal.aborted) return;
        setDetail(d);
        setState(d ? "ready" : "failed");
      });
    }, 0);
    return () => {
      clearTimeout(t);
      ctl.abort();
    };
  }, [orgId, id]);

  const r = detail?.row ?? row;
  return (
    <Dialog open={row !== null} onClose={onClose} title={r ? `${r.code} - ${r.consultant.name}` : "Submission"} footer={<Button variant="ghost" size="sm" onClick={onClose}>Close</Button>}>
      {r ? (
        <div data-submission-detail className="flex flex-col gap-3 text-[13.5px] text-ink-soft">
          <p>
            <b className="text-ink">{r.job.title}</b> ({r.job.code}) at {r.client.name}
          </p>
          <p className="flex flex-wrap items-center gap-2">
            <ApprovalChip state={r.approvalState} />
            <StatusChip status={r.status} />
            {r.resume ? <span>Resume {r.resume.version}{r.resume.updatedOn ? `, updated ${shortDate(r.resume.updatedOn)}` : ""}</span> : <span>No resume attached</span>}
          </p>
          {detail?.note ? <p>Note: {detail.note}</p> : null}
          {state === "loading" ? (
            <Skeleton className="h-16 w-full" />
          ) : state === "failed" ? (
            <p className="text-muted">The history didn&apos;t load.</p>
          ) : (
            <ol className="flex flex-col gap-1.5 border-t border-line pt-3" aria-label="History">
              {detail?.events.map((e) => (
                <li key={e.id} data-event-row={e.id} className="flex flex-wrap gap-x-2">
                  <span className="font-semibold text-ink">{EVENT_TEXT[e.kind] ?? pretty(e.kind)}</span>
                  {e.to ? <span>({pretty(e.from) ? `${pretty(e.from)} to ` : ""}{pretty(e.to)})</span> : null}
                  <span className="text-muted">{dateText(e.at)}</span>
                  {e.detail ? <span className="basis-full text-muted">{e.detail}</span> : null}
                </li>
              ))}
            </ol>
          )}
        </div>
      ) : null}
    </Dialog>
  );
}

export function WithdrawDialog({ row, busy, onClose, onConfirm }: { row: SubmissionRow | null; busy: boolean; onClose: () => void; onConfirm: () => void }) {
  return (
    <Dialog
      open={row !== null}
      onClose={onClose}
      title="Withdraw this draft?"
      description={row ? `${row.consultant.name} - ${row.job.title} at ${row.client.name}. The record leaves the board; its history is kept. Nothing is sent to anyone.` : undefined}
      footer={
        <>
          <Button variant="ghost" size="sm" onClick={onClose}>
            Keep it
          </Button>
          <Button variant="danger" size="sm" disabled={busy} onClick={onConfirm}>
            {busy ? "Withdrawing…" : "Withdraw draft"}
          </Button>
        </>
      }
    />
  );
}
