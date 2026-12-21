import { serverApiFetch } from "@/lib/api";

export async function GET(req: Request, { params }: { params: Promise<{ orgId: string; exportId: string }> }) {
  const { orgId, exportId } = await params;
  if (!/^\d{1,18}$/.test(orgId) || !/^\d{1,18}$/.test(exportId)) return Response.json({ error: "Not found." }, { status: 404 });
  try {
    const upstream = await serverApiFetch(`/api/orgs/${orgId}/reports/library/exports/${exportId}/download`);
    return new Response(upstream.body, { status: upstream.status, headers: { "content-type": upstream.headers.get("content-type") ?? "text/csv;charset=UTF-8", "content-disposition": upstream.headers.get("content-disposition") ?? "attachment" } });
  } catch {
    return Response.json({ error: "Couldn't reach the server." }, { status: 502 });
  }
}
