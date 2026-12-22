import { serverApiFetch } from "@/lib/api";
import { passthrough } from "@/lib/admin-proxy";

const FILTERS = ["actor", "orgId", "status", "from", "to"] as const;

/** BFF for the audited break-glass CSV export. */
export async function GET(request: Request) {
  const url = new URL(request.url);
  const qs = new URLSearchParams();
  const q = url.searchParams.get("q")?.trim();
  if (q) qs.set("actor", q);
  for (const key of FILTERS) {
    const value = url.searchParams.get(key);
    if (value) qs.set(key, value);
  }
  let res: Response;
  try {
    res = await serverApiFetch(`/api/admin/security/break-glass/export?${qs}`);
  } catch {
    return Response.json({ error: "Couldn't reach the server." }, { status: 502 });
  }
  return res.ok ? res : passthrough(res);
}
