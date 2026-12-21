export interface ReportSchedule {
  frequency: "NONE" | "WEEKLY" | "MONTHLY";
  day: number | null;
  time: string | null;
}

export interface ReportDefinition {
  id: number;
  name: string;
  description: string | null;
  family: string;
  reportType: string;
  sourceKey: string;
  ownerMemberId: number | null;
  status: string;
  schedule: ReportSchedule;
  lastRunAt: string | null;
  lastRunStatus: string | null;
  lastRunSummary: string | null;
  nextRunAt: string | null;
  metrics: string[];
  recipients: number[];
}

export interface ReportSource {
  key: string;
  family: string;
  reportType: string;
  label: string;
  metrics: string[];
  available: boolean;
}

export interface ReportExport {
  id: number;
  definitionId: number;
  runId: number | null;
  format: string;
  status: string;
  fileName: string | null;
  sizeKb: number | null;
  rowCount: number | null;
  requestedAt: string;
  expiresAt: string | null;
}

export interface ReportRun {
  id: number;
  definitionId: number;
  status: string;
  triggerKind: string;
  runByMemberId: number | null;
  startedAt: string;
  finishedAt: string | null;
  chartsCount: number | null;
  tablesCount: number | null;
  summary: string | null;
  errorLabel: string | null;
}

export interface ReportRunPage {
  items: ReportRun[];
  page: number;
  size: number;
  total: number;
  hasNext: boolean;
}

export interface ReportLibraryPage {
  items: ReportDefinition[];
  total: number;
}

async function request<T>(url: string, init?: RequestInit): Promise<{ ok: boolean; status: number; body: T | null }> {
  try {
    const response = await fetch(url, { ...init, headers: { accept: "application/json", ...(init?.body ? { "content-type": "application/json" } : {}), ...init?.headers }, cache: "no-store" });
    return { ok: response.ok, status: response.status, body: (await response.json().catch(() => null)) as T | null };
  } catch {
    return { ok: false, status: 0, body: null };
  }
}

export async function fetchReportLibrary(orgId: number | string): Promise<{ kind: "OK" | "DENIED" | "FAILED"; page?: ReportLibraryPage }> {
  const result = await request<ReportLibraryPage>(`/api/orgs/${orgId}/reports/library?size=100`);
  if (result.status === 403 || result.status === 404) return { kind: "DENIED" };
  if (!result.ok || !result.body || !Array.isArray(result.body.items)) return { kind: "FAILED" };
  return { kind: "OK", page: result.body };
}

export async function fetchReportSources(orgId: number | string): Promise<ReportSource[]> {
  const result = await request<ReportSource[]>(`/api/orgs/${orgId}/reports/library/sources`);
  return result.ok && Array.isArray(result.body) ? result.body : [];
}

export async function runReport(orgId: number | string, definitionId: number): Promise<boolean> {
  const result = await request(`/api/orgs/${orgId}/reports/library/${definitionId}/run`, { method: "POST" });
  return result.ok;
}

export async function exportReport(orgId: number | string, definitionId: number): Promise<ReportExport | null> {
  const result = await request<ReportExport>(`/api/orgs/${orgId}/reports/library/${definitionId}/export`, { method: "POST" });
  return result.ok && result.body ? result.body : null;
}

export async function fetchReportRuns(orgId: number | string, definitionId: number, page = 0): Promise<ReportRunPage | null> {
  const result = await request<ReportRunPage>(`/api/orgs/${orgId}/reports/library/${definitionId}/runs?page=${page}&size=25`);
  return result.ok && result.body ? result.body : null;
}

export async function fetchReportExports(orgId: number | string): Promise<ReportExport[]> {
  const result = await request<{ items?: ReportExport[] }>(`/api/orgs/${orgId}/reports/library/exports?size=100`);
  return result.ok && result.body && Array.isArray(result.body.items) ? result.body.items : [];
}

export async function createReport(orgId: number | string, source: ReportSource, name: string, schedule: ReportSchedule, range: 30 | 90): Promise<boolean> {
  const result = await request(`/api/orgs/${orgId}/reports/library`, {
    method: "POST",
    body: JSON.stringify({ name, description: null, sourceKey: source.key, family: source.family, params: { range }, metrics: source.metrics, recipients: [], schedule, status: "ACTIVE" }),
  });
  return result.ok;
}
