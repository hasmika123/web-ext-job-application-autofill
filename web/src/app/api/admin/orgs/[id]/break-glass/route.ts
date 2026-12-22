import { badBody, forward, onlyFields, readObject } from "@/lib/admin-proxy";

function validId(id: string) {
  return /^\d{1,18}$/.test(id);
}

/** GET/POST/DELETE /api/admin/orgs/{id}/break-glass - the reasoned support grant lifecycle. */
export async function GET(_request: Request, { params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!validId(id)) return Response.json({ error: "Not found." }, { status: 404 });
  return forward(`/api/admin/orgs/${id}/break-glass`);
}

export async function POST(request: Request, { params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!validId(id)) return Response.json({ error: "Not found." }, { status: 404 });
  const body = await readObject(request);
  if (!body) return badBody("Send a JSON object.");
  const bad = onlyFields(body, ["reason", "projections", "mfaToken", "mfaCode"]);
  if (bad) return badBody(bad);
  return forward(`/api/admin/orgs/${id}/break-glass`, { method: "POST", body: JSON.stringify(body) });
}

export async function DELETE(_request: Request, { params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!validId(id)) return Response.json({ error: "Not found." }, { status: 404 });
  return forward(`/api/admin/orgs/${id}/break-glass`, { method: "DELETE" });
}
