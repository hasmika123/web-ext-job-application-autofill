import { passthrough } from "@/lib/admin-proxy";
import { serverApiFetch } from "@/lib/api";

/** GET .../download: stream the approved Resume Builder PDF; Spring owns scope, approval and storage checks. */
export async function GET(_req: Request, { params }: { params: Promise<{ orgId: string; id: string }> }) {
  const { orgId, id } = await params;
  if (!/^\d{1,18}$/.test(orgId) || !/^\d{1,18}$/.test(id)) return Response.json({ error: "Not found." }, { status: 404 });
  let res: Response;
  try {
    res = await serverApiFetch(`/api/orgs/${orgId}/mkt/resumes/${id}/download`);
  } catch {
    return Response.json({ error: "Couldn't reach the server." }, { status: 502 });
  }
  if (!res.ok) return passthrough(res);
  const headers = new Headers();
  for (const name of ["content-type", "content-disposition", "content-length", "x-content-type-options"] as const) {
    const value = res.headers.get(name);
    if (value) headers.set(name, value);
  }
  headers.set("cache-control", "no-store");
  return new Response(await res.arrayBuffer(), { status: 200, headers });
}
