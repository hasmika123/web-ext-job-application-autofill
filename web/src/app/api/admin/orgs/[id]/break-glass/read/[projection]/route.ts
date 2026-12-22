import { forward } from "@/lib/admin-proxy";

const PROJECTIONS = new Set(["org-summary", "members", "licenses-usage", "hostnames", "audit-tail"]);

/** GET /api/admin/orgs/{id}/break-glass/read/{projection} - read one allow-listed, audited projection. */
export async function GET(_request: Request, { params }: { params: Promise<{ id: string; projection: string }> }) {
  const { id, projection } = await params;
  if (!/^\d{1,18}$/.test(id) || !PROJECTIONS.has(projection)) return Response.json({ error: "Not found." }, { status: 404 });
  return forward(`/api/admin/orgs/${id}/break-glass/read/${projection}`);
}
