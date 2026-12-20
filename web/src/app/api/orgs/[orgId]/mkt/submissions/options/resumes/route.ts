import { basePath, forward, notFound } from "@/lib/ent/marketer-ws/submissions-bff";

/** GET /api/orgs/{orgId}/mkt/submissions/options/resumes: approved resume choices for one consultant/job pair. */
export async function GET(request: Request, { params }: { params: Promise<{ orgId: string }> }) {
  const p = basePath((await params).orgId);
  return p ? forward(`${p}/options/resumes${new URL(request.url).search}`, { headers: { accept: "application/json" } }) : notFound();
}
