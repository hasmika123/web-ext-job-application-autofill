"use client";

import { useCallback, useEffect, useState } from "react";
import { Button, ConfirmTypedSheet, EmptyState, ErrorState, Skeleton, cn, type ConfirmTypedSpec } from "@kiwiply/ui";
import { createWebhook, deleteWebhook, fetchWebhookEvents, fetchWebhooks, rotateWebhook, testWebhook, updateWebhook, type EventDefinition, type Webhook } from "@/lib/ent/integrations";
import PageHeader from "@/components/ent/shell/ShellContext";
import WebhookDeliveriesSheet from "./WebhookDeliveriesSheet";

const CARD = "ent-card min-w-0 px-[14px] pb-3.5 pt-3";

export default function IntegrationsPage({ orgId, orgName, canManage = true }: { orgId: number; orgName: string; canManage?: boolean }) {
  const [items, setItems] = useState<Webhook[]>([]);
  const [events, setEvents] = useState<EventDefinition[]>([]);
  const [status, setStatus] = useState<"loading" | "ready" | "failed" | "denied">("loading");
  const [name, setName] = useState("");
  const [url, setUrl] = useState("");
  const [selected, setSelected] = useState<string[]>([]);
  const [secret, setSecret] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState<number | "new" | null>(null);
  const [typed, setTyped] = useState<ConfirmTypedSpec | null>(null);
  const [history, setHistory] = useState<Webhook | null>(null);

  const load = useCallback(async () => {
    setStatus("loading");
    const [webhooks, catalogue] = await Promise.all([fetchWebhooks(orgId), fetchWebhookEvents(orgId)]);
    setEvents(catalogue);
    if (webhooks.kind === "DENIED") setStatus("denied");
    else if (webhooks.kind === "OK") {
      setItems(webhooks.items ?? []);
      setStatus("ready");
    } else setStatus("failed");
  }, [orgId]);

  useEffect(() => {
    void load();
  }, [load]);

  async function add() {
    if (!name.trim() || !url.trim() || selected.length === 0) return;
    setBusy("new");
    setMessage(null);
    const result = await createWebhook(orgId, { name: name.trim(), url: url.trim(), events: selected });
    setBusy(null);
    if (!result) setMessage("The webhook could not be created. Use an HTTPS URL that resolves only to public addresses.");
    else {
      setName("");
      setUrl("");
      setSelected([]);
      setSecret(result.secret);
      setMessage("Webhook created. Store this secret now; it will not be shown again.");
      await load();
    }
  }

  async function toggle(row: Webhook) {
    setBusy(row.id);
    const ok = await updateWebhook(orgId, row, row.status === "PAUSED" ? "ACTIVE" : "PAUSED");
    setBusy(null);
    setMessage(ok ? "Webhook status updated." : "The webhook changed elsewhere; refresh and try again.");
    await load();
  }

  async function test(row: Webhook) {
    setBusy(row.id);
    const result = await testWebhook(orgId, row.id);
    setBusy(null);
    setMessage(result ? `Test sent: ${result.status ?? "no response"} in ${result.responseMs} ms.` : "The test request failed.");
    await load();
  }

  async function rotate(row: Webhook) {
    setBusy(row.id);
    const result = await rotateWebhook(orgId, row.id);
    setBusy(null);
    if (result) {
      setSecret(result.secret);
      setMessage("Secret rotated. Store the new secret now.");
      await load();
    } else setMessage("The secret could not be rotated.");
  }

  async function remove(row: Webhook) {
    setTyped({
      title: `Delete ${row.name}?`,
      body: "This stops outbound deliveries to this URL. Existing delivery history is kept for the organization.",
      confirmLabel: "Delete webhook",
      tone: "danger",
      placeholder: "Type the webhook name",
      expected: row.name,
      expectedLabel: "webhook name",
      run: async () => {
        setBusy(row.id);
        const ok = await deleteWebhook(orgId, row.id);
        setBusy(null);
        setMessage(ok ? "Webhook deleted." : "The webhook could not be deleted.");
        if (ok) await load();
        return ok ? { ok: true } : { ok: false, error: "The webhook could not be deleted." };
      },
    });
  }

  function toggleEvent(key: string) {
    setSelected((current) => current.includes(key) ? current.filter((item) => item !== key) : [...current, key]);
  }

  if (status === "denied") return <ErrorState what="Integrations" title="This page isn't part of your role" description="Ask an organization admin if you should manage webhooks." variant="inline" />;
  if (status === "failed") return <ErrorState what="Integrations" description="The webhook list did not load." onRetry={() => void load()} variant="inline" className={CARD} />;

  return (
    <div data-integrations data-status={status} className="ent-page flex flex-col gap-4 sm:gap-[17px]">
      <PageHeader title="Integrations" subtitle={`Connect ${orgName}'s systems with outbound events Kiwiply sends to URLs you control.`} />
      {secret ? <section className={`${CARD} border-accent`} role="alert"><h2 className="text-[17px] font-bold text-ink">Store this webhook secret</h2><p className="mt-1 text-[13px] text-muted">It is shown once and signs each request with HMAC-SHA256.</p><code className="mt-3 block overflow-x-auto rounded-[8px] bg-paper-2 px-3 py-2 text-[12px] text-ink">{secret}</code><Button type="button" variant="ghost" size="sm" className="mt-2" onClick={() => setSecret(null)}>I&apos;ve stored it</Button></section> : null}
      {canManage ? <section className={CARD} aria-labelledby="new-webhook"><h2 id="new-webhook" className="text-[17px] font-bold text-ink">New webhook</h2><p className="mt-1 text-[13px] text-muted">HTTPS only. Every DNS address must be public; redirects are not followed.</p><div className="mt-3 grid gap-2 sm:grid-cols-2"><label className="text-[12px] font-semibold text-ink-soft">Name<input value={name} onChange={(event) => setName(event.target.value)} placeholder="Production events" className="mt-1 min-h-9 w-full rounded-[8px] border border-line bg-paper px-2.5 text-[13px] font-normal text-ink" /></label><label className="text-[12px] font-semibold text-ink-soft">HTTPS URL<input value={url} onChange={(event) => setUrl(event.target.value)} placeholder="https://example.com/kiwiply" className="mt-1 min-h-9 w-full rounded-[8px] border border-line bg-paper px-2.5 text-[13px] font-normal text-ink" /></label></div><fieldset className="mt-3"><legend className="text-[12px] font-semibold text-ink-soft">Events</legend><div className="mt-1 flex flex-wrap gap-2">{events.map((event) => <label key={event.key} className="inline-flex items-center gap-1.5 rounded-full border border-line px-2.5 py-1.5 text-[12px] text-ink-soft"><input type="checkbox" checked={selected.includes(event.key)} onChange={() => toggleEvent(event.key)} />{event.key}</label>)}</div></fieldset><Button type="button" variant="accent" size="sm" className="mt-3" onClick={() => void add()} disabled={!name.trim() || !url.trim() || selected.length === 0 || busy === "new"}>{busy === "new" ? "Creating…" : "Create webhook"}</Button>{message ? <p role="status" className="mt-2 text-[12.5px] text-ink-soft">{message}</p> : null}</section> : null}
      <section className={CARD} aria-labelledby="webhooks-list"><div className="flex items-center justify-between gap-3"><div><h2 id="webhooks-list" className="text-[17px] font-bold text-ink">Webhook endpoints</h2><p className="mt-1 text-[13px] text-muted">Payloads are redacted, signed, retried, and isolated to this organization.</p></div><span className="text-[12px] font-semibold text-muted">{items.length} connected</span></div>{status === "loading" ? <Skeleton className="mt-4 h-28 w-full rounded-[10px]" /> : items.length === 0 ? <div className="mt-4"><EmptyState icon="🔗" title="No webhook endpoints yet" description="Add one above when another system should receive organization events." /></div> : <div className="mt-4 overflow-x-auto"><table className="w-full min-w-[820px] border-collapse text-left text-[13px]"><caption className="sr-only">Webhook endpoints</caption><thead><tr className="border-b border-line text-ink-soft"><th className="py-2 pr-3 font-semibold">Endpoint</th><th className="py-2 pr-3 font-semibold">Events</th><th className="py-2 pr-3 font-semibold">Status</th><th className="py-2 pr-3 font-semibold">Failures</th><th className="py-2 text-right font-semibold">Actions</th></tr></thead><tbody>{items.map((row) => <tr key={row.id} className="border-b border-line/60 last:border-b-0"><td className="py-2.5 pr-3"><div className="font-semibold text-ink">{row.name}</div><div className="max-w-[360px] truncate text-[12px] text-muted">{row.url}</div></td><td className="py-2.5 pr-3 text-ink-soft">{row.events.length} selected</td><td className="py-2.5 pr-3"><span className={cn("rounded-full px-2 py-1 text-[11px] font-semibold", row.status === "ACTIVE" ? "bg-emerald-50 text-emerald-700" : row.status === "FAILED" ? "bg-red-50 text-red-700" : "bg-paper-2 text-ink-soft")}>{row.status.toLowerCase()}</span></td><td className="py-2.5 pr-3 text-ink-soft">{row.failureCount}</td><td className="py-2.5 text-right"><div className="inline-flex flex-wrap justify-end gap-1.5"><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent" onClick={() => setHistory(row)}>History</button><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent" onClick={() => void test(row)} disabled={busy === row.id}>Test</button><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent" onClick={() => void toggle(row)} disabled={busy === row.id}>{row.status === "PAUSED" ? "Resume" : "Pause"}</button><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-ink-soft hover:border-accent hover:text-accent" onClick={() => void rotate(row)} disabled={busy === row.id}>Rotate</button><button type="button" className="rounded-[7px] border border-line px-2.5 py-1.5 text-[12px] font-semibold text-red-700 hover:border-red-500" onClick={() => void remove(row)} disabled={busy === row.id}>Delete</button></div></td></tr>)}</tbody></table></div>}</section>
      <ConfirmTypedSheet spec={typed} onClose={() => setTyped(null)} />
      <WebhookDeliveriesSheet orgId={orgId} webhook={history} onClose={() => setHistory(null)} />
    </div>
  );
}
