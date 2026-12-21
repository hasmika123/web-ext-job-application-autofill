import { forward } from "@/lib/admin-proxy";

type Context = { params: Promise<{ orgId: string; path?: string[] }> };

async function handle(req: Request, { params }: Context) {
  const { orgId, path = [] } = await params;
  if (!/^\d{1,18}$/.test(orgId) || path.some((part) => !part || part.includes("."))) return Response.json({ error: "Not found." }, { status: 404 });
  const suffix = path.map((part) => encodeURIComponent(part)).join("/");
  const query = new URL(req.url).search;
  const body = req.method === "GET" || req.method === "HEAD" || req.method === "DELETE" ? undefined : await req.text();
  return forward(`/api/orgs/${orgId}/reports/library${suffix ? `/${suffix}` : ""}${query}`, {
    method: req.method,
    headers: { accept: req.headers.get("accept") ?? "application/json", "content-type": req.headers.get("content-type") ?? "application/json", ...(req.headers.get("if-match") ? { "if-match": req.headers.get("if-match")! } : {}) },
    body,
  });
}

export const GET = handle;
export const POST = handle;
export const PATCH = handle;
export const DELETE = handle;
