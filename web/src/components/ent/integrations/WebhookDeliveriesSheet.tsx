"use client";

import { useCallback, useEffect, useState } from "react";
import { Button, EmptyState, ErrorState, SideSheet, Skeleton, cn, useNarrow } from "@kiwiply/ui";
import { fetchWebhookDeliveries, redeliverWebhook, type Delivery, type DeliveryPage, type Webhook } from "@/lib/ent/integrations";

function formatDate(value: string | null) {
  return value ? new Date(value).toLocaleString("en-US") : "—";
}

function statusClass(status: string) {
  return status === "DELIVERED" ? "bg-emerald-50 text-emerald-700" : status === "DEAD" || status === "FAILED" ? "bg-red-50 text-red-700" : "bg-paper-2 text-ink-soft";
}

export default function WebhookDeliveriesSheet({ orgId, webhook, onClose }: { orgId: number; webhook: Webhook | null; onClose: () => void }) {
  const narrow = useNarrow();
  const [pageNo, setPageNo] = useState(0);
  const [page, setPage] = useState<DeliveryPage | null>(null);
  const [state, setState] = useState<"loading" | "ready" | "failed">("loading");
  const [busy, setBusy] = useState<number | null>(null);

  const load = useCallback(async () => {
    if (!webhook) return;
    setState("loading");
    const result = await fetchWebhookDeliveries(orgId, webhook.id, pageNo);
    if (result) {
      setPage(result);
      setState("ready");
    } else setState("failed");
  }, [orgId, pageNo, webhook]);

  useEffect(() => {
    if (webhook) void load();
  }, [load, webhook]);

  async function redeliver(row: Delivery) {
    setBusy(row.id);
    const ok = await redeliverWebhook(orgId, row.webhookId, row.id);
    setBusy(null);
    if (ok) await load();
  }

  return (
    <SideSheet id="ent-webhook-deliveries" side="right" mode={narrow ? "fullscreen" : "overlay"} width={540} open={webhook !== null} onClose={onClose} title={webhook ? `${webhook.name} deliveries` : "Webhook deliveries"} description={webhook ? "Recent attempts stay scoped to this organization." : undefined}>
      <div className="flex flex-col gap-4">
        {state === "failed" ? <ErrorState what="delivery history" description="The delivery history did not load." onRetry={() => void load()} variant="inline" /> : null}
        {state === "loading" ? <Skeleton className="h-64 w-full rounded-[10px]" /> : null}
        {state === "ready" && page && page.items.length === 0 ? <EmptyState icon="↗" title="No deliveries yet" description="Matching events will appear here after the webhook receives its first queued delivery." /> : null}
        {state === "ready" && page && page.items.length > 0 ? <>
          <div className="overflow-x-auto rounded-[10px] border border-line">
            <table className="w-full min-w-[480px] border-collapse text-left text-[12px]">
              <caption className="sr-only">Webhook delivery history</caption>
              <thead><tr className="border-b border-line bg-paper-2 text-ink-soft"><th className="px-2.5 py-2 font-semibold">Event</th><th className="px-2.5 py-2 font-semibold">Status</th><th className="px-2.5 py-2 font-semibold">Attempt</th><th className="px-2.5 py-2 font-semibold">Response</th><th className="px-2.5 py-2 text-right font-semibold">Action</th></tr></thead>
              <tbody>{page.items.map((row) => <tr key={row.id} className="border-b border-line/60 align-top last:border-b-0"><td className="px-2.5 py-2.5"><div className="font-semibold text-ink">{row.eventType}</div><div className="mt-0.5 text-[11px] text-muted">{formatDate(row.createdAt)}</div></td><td className="px-2.5 py-2.5"><span className={cn("rounded-full px-2 py-1 text-[10.5px] font-semibold", statusClass(row.status))}>{row.status.toLowerCase()}</span>{row.error ? <div className="mt-1 max-w-[150px] break-words text-[11px] text-red-700">{row.error}</div> : null}</td><td className="px-2.5 py-2.5 text-ink-soft">{row.attempt}</td><td className="px-2.5 py-2.5 text-ink-soft">{row.responseStatus ?? "—"}{row.responseMs !== null ? <span className="text-muted"> · {row.responseMs} ms</span> : null}</td><td className="px-2.5 py-2.5 text-right">{row.status !== "PENDING" ? <Button type="button" size="sm" variant="ghost" disabled={busy === row.id} onClick={() => void redeliver(row)}>{busy === row.id ? "Queuing…" : "Redeliver"}</Button> : <span className="text-[11px] text-muted">Queued</span>}</td></tr>)}</tbody>
            </table>
          </div>
          <div className="flex items-center justify-between gap-3 text-[12px] text-muted"><span>{page.total} recorded {page.total === 1 ? "delivery" : "deliveries"}</span><div className="flex gap-2"><Button type="button" size="sm" variant="ghost" disabled={pageNo === 0} onClick={() => setPageNo((value) => Math.max(0, value - 1))}>Previous</Button><Button type="button" size="sm" variant="ghost" disabled={!page.hasNext} onClick={() => setPageNo((value) => value + 1)}>Next</Button></div></div>
        </> : null}
      </div>
    </SideSheet>
  );
}
