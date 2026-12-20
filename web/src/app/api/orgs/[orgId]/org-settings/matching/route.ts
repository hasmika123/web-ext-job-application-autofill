import { badBody, forward, onlyFields, readObject } from "@/lib/admin-proxy";

/** GET /api/orgs/{orgId}/org-settings/matching: the organization's nightly AI matching switch and licensed coverage. */
export async function GET(_req: Request, { params }: { params: Promise<{ orgId: string }> }) {
  const { orgId } = await params;
  if (!/^\d{1,18}$/.test(orgId)) return Response.json({ error: "Not found." }, { status: 404 });
  return forward(`/api/orgs/${orgId}/org-settings/matching`);
}

/** PUT /api/orgs/{orgId}/org-settings/matching: shape only; the API owns authorization, platform gating and audit. */
export async function PUT(request: Request, { params }: { params: Promise<{ orgId: string }> }) {
  const { orgId } = await params;
  if (!/^\d{1,18}$/.test(orgId)) return Response.json({ error: "Not found." }, { status: 404 });
  const body = await readObject(request);
  if (!body) return badBody("Send a JSON object.");
  const bad = onlyFields(body, ["enabled"]);
  if (bad) return badBody(bad);
  return forward(`/api/orgs/${orgId}/org-settings/matching`, { method: "PUT", body: JSON.stringify(body) });
}
