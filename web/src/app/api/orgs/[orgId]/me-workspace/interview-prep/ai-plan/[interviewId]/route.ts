import { prepCall } from "../../_bff/shared";

/** POST /api/orgs/{orgId}/me-workspace/interview-prep/ai-plan/{interviewId}: private consultant-owned AI plan. */
export async function POST(req: Request, { params }: { params: Promise<{ orgId: string; interviewId: string }> }) {
  return prepCall(params, "", { method: "POST" }, req);
}
