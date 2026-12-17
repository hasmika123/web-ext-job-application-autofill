import { apiUrl } from "@/lib/config";
import { getAccessToken } from "@/lib/auth";
import { demoReadOnly } from "@/lib/demo-server";

/**
 * POST /api/ai/parse-resume — thin authenticated proxy to the Spring endpoint (the
 * browser never calls Spring directly; the JWT stays in httpOnly cookies). The body
 * must contain extracted text only; original file bytes cannot be scrubbed safely.
 */
const MAX_BODY_BYTES = 1 * 1024 * 1024;

export async function POST(request: Request) {
  const token = await getAccessToken();
  if (!token) {
    return Response.json({ error: "You're not signed in." }, { status: 401 });
  }

  let raw: string;
  try {
    raw = await request.text();
  } catch {
    return Response.json({ error: "Invalid request." }, { status: 400 });
  }
  if (raw.length > MAX_BODY_BYTES) {
    return Response.json({ error: "Resume text is too long." }, { status: 413 });
  }
  try {
    const body = JSON.parse(raw) as { fileBase64?: unknown };
    if (typeof body.fileBase64 === "string" && body.fileBase64.trim()) {
      return Response.json({ error: "Send extracted resume text instead of the original file." }, { status: 422 });
    }
  } catch {
    return Response.json({ error: "Invalid request." }, { status: 400 });
  }

  let res: Response;
  try {
    res = await fetch(apiUrl("/api/ai/parse-resume"), {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: raw,
      cache: "no-store",
    });
  } catch {
    return Response.json({ error: "Couldn't reach the server." }, { status: 502 });
  }
  if (res.status === 401) {
    return Response.json({ error: "Your session expired — please sign in again." }, { status: 401 });
  }

  const demo = await demoReadOnly(res);
  if (demo) return demo;

  const data = await res.json().catch(() => ({}));
  return Response.json(data, { status: res.status });
}
