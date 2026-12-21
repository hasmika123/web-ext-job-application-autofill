export interface Webhook {
  id: number;
  name: string;
  url: string;
  events: string[];
  status: string;
  failureCount: number;
  lastDeliveryAt: string | null;
  lastStatus: number | null;
  createdAt: string;
  version: number;
}

export interface EventDefinition {
  key: string;
  sample: Record<string, unknown>;
}

export interface TestResult {
  status: number | null;
  responseMs: number;
}

export interface Delivery {
  id: number;
  webhookId: number;
  eventId: string;
  eventType: string;
  attempt: number;
  status: string;
  responseStatus: number | null;
  responseMs: number | null;
  error: string | null;
  nextAttemptAt: string | null;
  deliveredAt: string | null;
  createdAt: string;
}

export interface DeliveryPage {
  items: Delivery[];
  page: number;
  size: number;
  total: number;
  hasNext: boolean;
}

async function request<T>(url: string, init?: RequestInit): Promise<{ ok: boolean; status: number; body: T | null }> {
  try {
    const response = await fetch(url, { ...init, headers: { accept: "application/json", ...(init?.body ? { "content-type": "application/json" } : {}), ...init?.headers }, cache: "no-store" });
    return { ok: response.ok, status: response.status, body: (await response.json().catch(() => null)) as T | null };
  } catch {
    return { ok: false, status: 0, body: null };
  }
}

export async function fetchWebhooks(orgId: number | string): Promise<{ kind: "OK" | "DENIED" | "FAILED"; items?: Webhook[] }> {
  const result = await request<Webhook[]>(`/api/orgs/${orgId}/integrations/webhooks`);
  if (result.status === 403 || result.status === 404) return { kind: "DENIED" };
  if (!result.ok || !Array.isArray(result.body)) return { kind: "FAILED" };
  return { kind: "OK", items: result.body };
}

export async function fetchWebhookEvents(orgId: number | string): Promise<EventDefinition[]> {
  const result = await request<EventDefinition[]>(`/api/orgs/${orgId}/integrations/events`);
  return result.ok && Array.isArray(result.body) ? result.body : [];
}

export async function createWebhook(orgId: number | string, body: { name: string; url: string; events: string[] }): Promise<{ webhook: Webhook; secret: string } | null> {
  const result = await request<{ webhook: Webhook; secret: string }>(`/api/orgs/${orgId}/integrations/webhooks`, { method: "POST", body: JSON.stringify(body) });
  return result.ok && result.body ? result.body : null;
}

export async function updateWebhook(orgId: number | string, webhook: Webhook, status: "ACTIVE" | "PAUSED"): Promise<boolean> {
  const result = await request(`/api/orgs/${orgId}/integrations/webhooks/${webhook.id}`, { method: "PATCH", headers: { "if-match": String(webhook.version) }, body: JSON.stringify({ status }) });
  return result.ok;
}

export async function testWebhook(orgId: number | string, id: number): Promise<TestResult | null> {
  const result = await request<TestResult>(`/api/orgs/${orgId}/integrations/webhooks/${id}/test`, { method: "POST" });
  return result.ok && result.body ? result.body : null;
}

export async function rotateWebhook(orgId: number | string, id: number): Promise<{ webhook: Webhook; secret: string } | null> {
  const result = await request<{ webhook: Webhook; secret: string }>(`/api/orgs/${orgId}/integrations/webhooks/${id}/rotate-secret`, { method: "POST" });
  return result.ok && result.body ? result.body : null;
}

export async function deleteWebhook(orgId: number | string, id: number): Promise<boolean> {
  const result = await request(`/api/orgs/${orgId}/integrations/webhooks/${id}`, { method: "DELETE" });
  return result.ok;
}

export async function fetchWebhookDeliveries(orgId: number | string, id: number, page = 0): Promise<DeliveryPage | null> {
  const result = await request<DeliveryPage>(`/api/orgs/${orgId}/integrations/webhooks/${id}/deliveries?page=${page}&size=25`);
  return result.ok && result.body ? result.body : null;
}

export async function redeliverWebhook(orgId: number | string, webhookId: number, deliveryId: number): Promise<boolean> {
  const result = await request(`/api/orgs/${orgId}/integrations/webhooks/${webhookId}/deliveries/${deliveryId}/redeliver`, { method: "POST" });
  return result.ok;
}
