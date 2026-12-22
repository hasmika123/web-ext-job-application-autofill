import { serverApiFetch } from "@/lib/api";
import { passthrough } from "@/lib/admin-proxy";

const FILTERS = ["actor", "orgId", "status", "from", "to"] as const;

function backendQuery(url: URL, includePaging: boolean) {
  const qs = new URLSearchParams();
  const q = url.searchParams.get("q")?.trim();
  if (q) qs.set("actor", q);
  for (const key of FILTERS) {
    const value = url.searchParams.get(key);
    if (value) qs.set(key, value);
  }
  if (includePaging) {
    qs.set("page", String(Math.max(0, Number.parseInt(url.searchParams.get("page") ?? "0", 10) || 0)));
    qs.set("size", String(Math.min(100, Math.max(1, Number.parseInt(url.searchParams.get("size") ?? "20", 10) || 20))));
  }
  return qs;
}

/** BFF for the live platform Security break-glass grant log. */
export async function GET(request: Request) {
  const url = new URL(request.url);
  let res: Response;
  try {
    res = await serverApiFetch(`/api/admin/security/break-glass?${backendQuery(url, true)}`);
  } catch {
    return Response.json({ error: "Couldn't reach the server." }, { status: 502 });
  }
  if (!res.ok) return passthrough(res);
  const items = (await res.json().catch(() => [])) as unknown[];
  const page = Math.max(0, Number.parseInt(url.searchParams.get("page") ?? "0", 10) || 0);
  const size = Math.min(100, Math.max(1, Number.parseInt(url.searchParams.get("size") ?? "20", 10) || 20));
  const total = Number.parseInt(res.headers.get("x-total-count") ?? String(items.length), 10) || 0;
  return Response.json({ items, total, page, size });
}
