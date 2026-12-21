"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { Button, EmptyState, ErrorState, Skeleton, cn } from "@kiwiply/ui";
import { createReport, exportReport, fetchReportLibrary, fetchReportSources, runReport, type ReportDefinition, type ReportSchedule, type ReportSource } from "@/lib/ent/reports-library";
import ReportExportsPanel from "./ReportExportsPanel";
import ReportRunsSheet from "./ReportRunsSheet";

const CARD = "ent-card min-w-0 px-[14px] pb-3.5 pt-3";

export default function ReportLibraryPanel({ orgId, view = "library" }: { orgId: number; view?: "library" | "exports" }) {
  const [items, setItems] = useState<ReportDefinition[]>([]);
  const [sources, setSources] = useState<ReportSource[]>([]);
  const [status, setStatus] = useState<"loading" | "ready" | "failed" | "denied">("loading");
  const [busy, setBusy] = useState<number | "new" | null>(null);
  const [name, setName] = useState("");
  const [frequency, setFrequency] = useState<ReportSchedule["frequency"]>("NONE");
  const [day, setDay] = useState(1);
  const [time, setTime] = useState("09:00");
  const [range, setRange] = useState<30 | 90>(30);
  const [message, setMessage] = useState<string | null>(null);
  const [history, setHistory] = useState<ReportDefinition | null>(null);

  const load = useCallback(async () => {
    setStatus("loading");
    const [library, availableSources] = await Promise.all([fetchReportLibrary(orgId), fetchReportSources(orgId)]);
    setSources(availableSources.filter((source) => source.available));
    if (library.kind === "DENIED") setStatus("denied");
    else if (library.kind === "OK" && library.page) {
      setItems(library.page.items);
      setStatus("ready");
    } else setStatus("failed");
  }, [orgId]);

  useEffect(() => {
    void load();
  }, [load]);

  const source = sources[0];
  const schedule: ReportSchedule = useMemo(() => ({ frequency, day: frequency === "NONE" ? null : day, time: frequency === "NONE" ? null : time }), [day, frequency, time]);

  async function addReport() {
    if (!source || !name.trim()) return;
    setBusy("new");
    setMessage(null);
    const ok = await createReport(orgId, source, name.trim(), schedule, range);
    setBusy(null);
    if (ok) {
      setName("");
      setMessage("Report saved.");
      await load();
    } else setMessage("The report could not be saved.");
  }

  async function run(id: number) {
    setBusy(id);
    setMessage(null);
    const ok = await runReport(orgId, id);
    setBusy(null);
    setMessage(ok ? "Report run completed." : "The report run failed.");
    await load();
  }

  async function download(id: number) {
    setBusy(id);
    const file = await exportReport(orgId, id);
    setBusy(null);
    if (file) window.location.assign(`/api/orgs/${orgId}/reports/library/exports/${file.id}/download`);
    else setMessage("The export could not be created.");
  }

  if (status === "denied") return <ErrorState what="the Reports Library" title="This page isn't part of your role" description="Ask an organization admin if you should manage saved reports." variant="inline" />;
  if (status === "failed") return <ErrorState what="the Reports Library" description="The saved reports did not load." onRetry={() => void load()} variant="inline" className={CARD} />;
  if (view === "exports") return <ReportExportsPanel orgId={orgId} />;

  return (
    <div data-report-library data-status={status} className="flex flex-col gap-4">
      <section className={CARD} aria-labelledby="report-library-new">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 id="report-library-new" className="text-[17px] font-bold text-ink">Save a report</h2>
            <p className="mt-1 text-[13px] text-muted">Start with the live pipeline overview. Scheduled runs use the same tenant-scoped numbers as the Reports page.</p>
          </div>
          <span className="rounded-full bg-paper-2 px-2.5 py-1 text-[12px] font-semibold text-ink-soft">{source ? source.label : "Loading sources"}</span>
        </div>
        <div className="mt-3 grid gap-2 sm:grid-cols-[minmax(220px,1fr)_120px_120px_110px_110px_auto] sm:items-end">
          <label className="text-[12px] font-semibold text-ink-soft">Report name<input value={name} onChange={(event) => setName(event.target.value)} placeholder="Pipeline review" className="mt-1 min-h-9 w-full rounded-[8px] border border-line bg-paper px-2.5 text-[13px] font-normal text-ink outline-none focus:border-accent" /></label>
          <label className="text-[12px] font-semibold text-ink-soft">Window<select value={range} onChange={(event) => setRange(Number(event.target.value) as 30 | 90)} className="mt-1 min-h-9 w-full rounded-[8px] border border-line bg-paper px-2.5 text-[13px] font-normal text-ink"><option value={30}>30 days</option><option value={90}>90 days</option></select></label>
          <label className="text-[12px] font-semibold text-ink-soft">Schedule<select value={frequency} onChange={(event) => setFrequency(event.target.value as ReportSchedule["frequency"])} className="mt-1 min-h-9 w-full rounded-[8px] border border-line bg-paper px-2.5 text-[13px] font-normal text-ink"><option value="NONE">Manual</option><option value="WEEKLY">Weekly</option><option value="MONTHLY">Monthly</option></select></label>
          {frequency !== "NONE" ? <label className="text-[12px] font-semibold text-ink-soft">Day<input type="number" min={1} max={frequency === "WEEKLY" ? 7 : 31} value={day} onChange={(event) => setDay(Number(event.target.value))} className="mt-1 min-h-9 w-full rounded-[8px] border border-line bg-paper px-2.5 text-[13px] font-normal text-ink" /></label> : <span />}
          {frequency !== "NONE" ? <label className="text-[12px] font-semibold text-ink-soft">UTC time<input type="time" value={time} onChange={(event) => setTime(event.target.value)} className="mt-1 min-h-9 w-full rounded-[8px] border border-line bg-paper px-2.5 text-[13px] font-normal text-ink" /></label> : <span />}
          <Button type="button" variant="accent" size="sm" onClick={() => void addReport()} disabled={!source || !name.trim() || busy === "new"}>{busy === "new" ? "Saving…" : "Save report"}</Button>
        </div>
        {message ? <p role="status" className="mt-2 text-[12.5px] text-ink-soft">{message}</p> : null}
      </section>

      <section className={CARD} aria-labelledby="report-library-list">
        <div className="flex items-center justify-between gap-3"><div><h2 id="report-library-list" className="text-[17px] font-bold text-ink">Saved reports</h2><p className="mt-1 text-[13px] text-muted">Run manually, export CSV, or keep an hourly scheduler responsible for the next run.</p></div><span className="text-[12px] font-semibold text-muted">{items.length} saved</span></div>
        {status === "loading" ? <Skeleton className="mt-4 h-32 w-full rounded-[10px]" /> : items.length === 0 ? <div className="mt-4"><EmptyState icon="📊" title="No saved reports yet" description="Save the pipeline overview above when you want a reusable report definition." /></div> : <div className="mt-4 overflow-x-auto"><table className="w-full min-w-[760px] border-collapse text-left text-[13px]"><caption className="sr-only">Saved reports</caption><thead><tr className="border-b border-line text-ink-soft"><th className="py-2 pr-3 font-semibold">Report</th><th className="py-2 pr-3 font-semibold">Schedule</th><th className="py-2 pr-3 font-semibold">Last run</th><th className="py-2 pr-3 font-semibold">Next run</th><th className="py-2 text-right font-semibold">Actions</th></tr></thead><tbody>{items.map((item) => <tr key={item.id} className="border-b border-line/60 last:border-b-0"><td className="py-2.5 pr-3"><div className="font-semibold text-ink">{item.name}</div><div className="text-[12px] text-muted">{item.sourceKey} · {item.status.toLowerCase()}</div></td><td className="py-2.5 pr-3 text-ink-soft">{formatSchedule(item.schedule)}</td><td className="py-2.5 pr-3 text-ink-soft">{item.lastRunStatus ? `${item.lastRunStatus.toLowerCase()}${item.lastRunAt ? ` · ${formatDate(item.lastRunAt)}` : ""}` : "Not run"}</td><td className="py-2.5 pr-3 text-ink-soft">{item.nextRunAt ? formatDate(item.nextRunAt) : "Manual"}</td><td className="py-2.5 text-right"><div className="inline-flex flex-wrap justify-end gap-1.5"><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent" onClick={() => setHistory(item)}>History</button><button type="button" className={cn("rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent", busy === item.id && "opacity-60")} onClick={() => void run(item.id)} disabled={busy === item.id}>Run now</button><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent" onClick={() => void download(item.id)} disabled={busy === item.id}>CSV</button></div></td></tr>)}</tbody></table></div>}
      </section>
      <ReportRunsSheet orgId={orgId} report={history} onClose={() => setHistory(null)} />
    </div>
  );
}

function formatSchedule(schedule: ReportSchedule) {
  // The Exports tab is rendered by ReportExportsPanel below; this formatter stays shared with that table.
  if (schedule.frequency === "NONE") return "Manual";
  return `${schedule.frequency.toLowerCase()} · day ${schedule.day ?? "—"} · ${schedule.time ?? "—"} UTC`;
}

function formatDate(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });
}
