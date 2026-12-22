import { badBody, forward, onlyFields, readObject } from "@/lib/admin-proxy";

/** POST /api/admin/domains/{id}/google-origin { registered, reason } (X3.7). */
export async function POST(request: Request, { params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!/^\d{1,18}$/.test(id)) return Response.json({ error: "Not found." }, { status: 404 });
  const body = await readObject(request);
  if (!body) return badBody("Send a JSON object.");
  const bad = onlyFields(body, ["registered", "reason"]);
  if (bad) return badBody(bad);
  if (typeof body.registered !== "boolean" || typeof body.reason !== "string") return badBody("Send registered and reason.");
  return forward(`/api/admin/domains/${id}/google-origin`, { method: "POST", body: JSON.stringify(body) });
}
