/** Organization Settings, nightly AI job matching: the platform master switch and this organization's opt-in. */
export interface MatchingSettings {
  platformEnabled: boolean;
  enabled: boolean;
  licensed: { consultants: number; total: number; featureName: string };
}

export type MatchingResult =
  | { kind: "OK"; settings: MatchingSettings }
  | { kind: "DEMO" }
  | { kind: "DENIED" }
  | { kind: "PLATFORM_OFF" }
  | { kind: "INVALID"; message: string }
  | { kind: "FAILED" };

const isObj = (value: unknown): value is Record<string, unknown> => typeof value === "object" && value !== null && !Array.isArray(value);
const num = (value: unknown): number | null => (typeof value === "number" && Number.isFinite(value) ? value : null);

export function parseMatchingSettings(json: unknown): MatchingSettings | null {
  if (!isObj(json) || typeof json.platformEnabled !== "boolean" || typeof json.enabled !== "boolean" || !isObj(json.licensed)) return null;
  return {
    platformEnabled: json.platformEnabled,
    enabled: json.enabled,
    licensed: {
      consultants: num(json.licensed.consultants) ?? 0,
      total: num(json.licensed.total) ?? 0,
      featureName: typeof json.licensed.featureName === "string" && json.licensed.featureName ? json.licensed.featureName : "AI job matching",
    },
  };
}

const url = (orgId: number | string) => `/api/orgs/${orgId}/org-settings/matching`;

export async function fetchMatchingSettings(orgId: number | string, signal?: AbortSignal): Promise<MatchingResult> {
  try {
    const res = await fetch(url(orgId), { headers: { accept: "application/json" }, cache: "no-store", signal });
    if (res.status === 403 || res.status === 404) return { kind: "DENIED" };
    if (!res.ok) return { kind: "FAILED" };
    const settings = parseMatchingSettings(await res.json().catch(() => null));
    return settings ? { kind: "OK", settings } : { kind: "FAILED" };
  } catch {
    return { kind: "FAILED" };
  }
}

export async function saveMatchingSettings(orgId: number | string, body: { enabled?: boolean }): Promise<MatchingResult> {
  try {
    const res = await fetch(url(orgId), {
      method: "PUT",
      headers: { accept: "application/json", "content-type": "application/json" },
      body: JSON.stringify(body),
      cache: "no-store",
    });
    const json: unknown = await res.json().catch(() => null);
    const object = isObj(json) ? json : {};
    if (res.status === 403 && object.code === "DEMO_READ_ONLY") return { kind: "DEMO" };
    if (res.status === 409 && object.code === "MATCHING_PLATFORM_OFF") return { kind: "PLATFORM_OFF" };
    if (res.status === 403 || res.status === 404) return { kind: "DENIED" };
    if (res.status === 422 || res.status === 400) return { kind: "INVALID", message: typeof object.error === "string" ? object.error : "That change was not accepted." };
    if (!res.ok) return { kind: "FAILED" };
    const settings = parseMatchingSettings(json);
    return settings ? { kind: "OK", settings } : { kind: "FAILED" };
  } catch {
    return { kind: "FAILED" };
  }
}

export const MATCHING_EXPLAINER =
  "Kiwiply can create nightly AI job matches for this organization. Consultants review their matches themselves; matching never applies or submits for them.";
export const MATCHING_UNAVAILABLE = "Not available on your plan yet. Contact support.";
