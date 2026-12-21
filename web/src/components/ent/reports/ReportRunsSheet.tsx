"use client";

import { useCallback, useEffect, useState } from "react";
import { EmptyState, ErrorState, SideSheet, Skeleton, cn, useNarrow } from "@kiwiply/ui";
import { fetchReportRuns, type ReportDefinition, type ReportRunPage } from "@/lib/ent/reports-library";

function date(value: string | null) {
  return value ? new Date(value).toLocaleString("en-US") : "—";
}

export default function ReportRunsSheet({ orgId, report, onClose }: { orgId: number; report: ReportDefinition | null; onClose: () => void }) {
  const narrow = useNarrow();
  const [pageNo, setPageNo] = useState(0);
  const [page, setPage] = useState<ReportRunPage | null>(null);
  const [state, setState] = useState<"loading" | "ready" | "failed">("loading");

  const load = useCallback(async () => {
    if (!report) return;
    setState("loading");
    const result = await fetchReportRuns(orgId, report.id, pageNo);
    if (result) {
      setPage(result);
      setState("ready");
    } else setState("failed");
  }, [orgId, pageNo, report]);

  useEffect(() => {
    if (report) void load();
  }, [load, report]);

  return (
    <SideSheet id="ent-report-runs" side="right" mode={narrow ? "fullscreen" : "overlay"} width={540} open={report !== null} onClose={onClose} title={report ? `${report.name} history` : "Report history"} description={report ? "Manual and scheduled runs stay scoped to this organization." : undefined}>
      <div className="flex flex-col gap-4">
        {state === "failed" ? <ErrorState what="report history" description="The report history did not load." onRetry={() => void load()} variant="inline" /> : null}
        {state === "loading" ? <Skeleton className="h-64 w-full rounded-[10px]" /> : null}
        {state === "ready" && page && page.items.length === 0 ? <EmptyState icon="◷" title="No runs yet" description="Run this report manually or wait for its next scheduled occurrence." /> : null}
        {state === "ready" && page && page.items.length > 0 ? <>
          <div className="overflow-x-auto rounded-[10px] border border-line"><table className="w-full min-w-[500px] border-collapse text-left text-[12px]"><caption className="sr-only">Saved report run history</caption><thead><tr className="border-b border-line bg-paper-2 text-ink-soft"><th className="px-2.5 py-2 font-semibold">Started</th><th className="px-2.5 py-2 font-semibold">Trigger</th><th className="px-2.5 py-2 font-semibold">Status</th><th className="px-2.5 py-2 font-semibold">Summary</th></tr></thead><tbody>{page.items.map((row) => <tr key={row.id} className="border-b border-line/60 align-top last:border-b-0"><td className="px-2.5 py-2.5 text-ink-soft">{date(row.startedAt)}<div className="mt-0.5 text-[11px] text-muted">Finished {date(row.finishedAt)}</div></td><td className="px-2.5 py-2.5 text-ink-soft">{row.triggerKind.toLowerCase()}</td><td className="px-2.5 py-2.5"><span className={cn("rounded-full px-2 py-1 text-[10.5px] font-semibold", row.status === "COMPLETED" ? "bg-emerald-50 text-emerald-700" : "bg-red-50 text-red-700")}>{row.status.toLowerCase()}</span>{row.errorLabel ? <div className="mt-1 max-w-[140px] break-words text-[11px] text-red-700">{row.errorLabel}</div> : null}</td><td className="max-w-[230px] px-2.5 py-2.5 text-ink-soft">{row.summary ?? "—"}</td></tr>)}</tbody></table></div>
          <div className="flex items-center justify-between gap-3 text-[12px] text-muted"><span>{page.total} recorded {page.total === 1 ? "run" : "runs"}</span><div className="flex gap-2"><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 font-semibold text-ink-soft disabled:opacity-50" disabled={pageNo === 0} onClick={() => setPageNo((value) => Math.max(0, value - 1))}>Previous</button><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 font-semibold text-ink-soft disabled:opacity-50" disabled={!page.hasNext} onClick={() => setPageNo((value) => value + 1)}>Next</button></div></div>
        </> : null}
      </div>
    </SideSheet>
  );
}
