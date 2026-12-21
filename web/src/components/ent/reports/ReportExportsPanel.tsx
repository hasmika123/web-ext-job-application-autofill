"use client";

import { useCallback, useEffect, useState } from "react";
import { EmptyState, Skeleton } from "@kiwiply/ui";
import { fetchReportExports, type ReportExport } from "@/lib/ent/reports-library";

const CARD = "ent-card min-w-0 px-[14px] pb-3.5 pt-3";

export default function ReportExportsPanel({ orgId }: { orgId: number }) {
  const [items, setItems] = useState<ReportExport[]>([]);
  const [loading, setLoading] = useState(true);
  const load = useCallback(async () => {
    setLoading(true);
    setItems(await fetchReportExports(orgId));
    setLoading(false);
  }, [orgId]);
  useEffect(() => {
    void load();
  }, [load]);
  return (
    <section className={CARD} aria-labelledby="report-exports">
      <div className="flex items-center justify-between gap-3">
        <div><h2 id="report-exports" className="text-[17px] font-bold text-ink">CSV exports</h2><p className="mt-1 text-[13px] text-muted">Exports are stored for 24 hours and remain scoped to this organization.</p></div>
        <span className="text-[12px] font-semibold text-muted">{items.length} files</span>
      </div>
      {loading ? <Skeleton className="mt-4 h-28 w-full rounded-[10px]" /> : items.length === 0 ? <div className="mt-4"><EmptyState icon="📄" title="No exports yet" description="Create a CSV from the Library tab after running a saved report." /></div> : (
        <div className="mt-4 overflow-x-auto"><table className="w-full min-w-[560px] border-collapse text-left text-[13px]"><caption className="sr-only">Report exports</caption><thead><tr className="border-b border-line text-ink-soft"><th className="py-2 pr-3 font-semibold">File</th><th className="py-2 pr-3 font-semibold">Rows</th><th className="py-2 pr-3 font-semibold">Requested</th><th className="py-2 text-right font-semibold">Action</th></tr></thead><tbody>
          {items.map((item) => <tr key={item.id} className="border-b border-line/60 last:border-b-0"><td className="py-2.5 pr-3 font-semibold text-ink">{item.fileName ?? "Export " + item.id}</td><td className="py-2.5 pr-3 text-ink-soft">{item.rowCount ?? "—"}</td><td className="py-2.5 pr-3 text-ink-soft">{new Date(item.requestedAt).toLocaleString()}</td><td className="py-2.5 text-right"><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent" disabled={item.status !== "READY"} onClick={() => window.location.assign("/api/orgs/" + orgId + "/reports/library/exports/" + item.id + "/download")}>Download</button></td></tr>)}
        </tbody></table></div>
      )}
    </section>
  );
}
