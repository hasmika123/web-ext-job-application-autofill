import { forward } from "@/lib/admin-proxy";

/** POST /api/admin/orgs/{id}/break-glass/challenge - send a purpose-bound step-up code. */
export async function POST(_request: Request, { params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!/^\d{1,18}$/.test(id)) return Response.json({ error: "Not found." }, { status: 404 });
  return forward(`/api/admin/orgs/${id}/break-glass/challenge`, { method: "POST" });
}
