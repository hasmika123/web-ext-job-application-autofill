// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const serverApiFetch = vi.fn<(path: string, init?: RequestInit) => Promise<Response>>();
const passthrough = vi.fn<(res: Response) => Promise<Response>>(async (res) => new Response(null, { status: res.status }));
vi.mock("@/lib/api", () => ({ serverApiFetch: (path: string, init?: RequestInit) => serverApiFetch(path, init) }));
vi.mock("@/lib/admin-proxy", () => ({ passthrough: (res: Response) => passthrough(res) }));

import { GET } from "./route";

const ctx = (orgId: string, id: string) => ({ params: Promise.resolve({ orgId, id }) });
const url = "http://web.test/api/orgs/2/mkt/resumes/10/download";

beforeEach(() => {
  serverApiFetch.mockReset();
  passthrough.mockClear();
});
afterEach(() => vi.restoreAllMocks());

describe("GET marketer resume download BFF", () => {
  it("streams the approved PDF bytes and preserves the safe file headers", async () => {
    serverApiFetch.mockResolvedValue(new Response(new Uint8Array([37, 80, 68, 70]), {
      status: 200,
      headers: {
        "content-type": "application/pdf",
        "content-disposition": 'attachment; filename="alex-resume.pdf"',
        "content-length": "4",
        "x-content-type-options": "nosniff",
      },
    }));

    const res = await GET(new Request(url), ctx("2", "10"));

    expect(res.status).toBe(200);
    expect(new Uint8Array(await res.arrayBuffer())).toEqual(new Uint8Array([37, 80, 68, 70]));
    expect(res.headers.get("content-type")).toBe("application/pdf");
    expect(res.headers.get("content-disposition")).toContain('filename="alex-resume.pdf"');
    expect(res.headers.get("content-length")).toBe("4");
    expect(res.headers.get("x-content-type-options")).toBe("nosniff");
    expect(res.headers.get("cache-control")).toBe("no-store");
    expect(serverApiFetch).toHaveBeenCalledWith("/api/orgs/2/mkt/resumes/10/download", undefined);
  });

  it("rejects invalid ids before the API and relays API refusals", async () => {
    expect((await GET(new Request(url), ctx("bad", "10"))).status).toBe(404);
    expect(serverApiFetch).not.toHaveBeenCalled();

    const denied = new Response(JSON.stringify({ detail: "Not approved.", code: "RESUME_NOT_APPROVED" }), {
      status: 409,
      headers: { "content-type": "application/problem+json" },
    });
    serverApiFetch.mockResolvedValue(denied);
    expect((await GET(new Request(url), ctx("2", "10"))).status).toBe(409);
    expect(passthrough).toHaveBeenCalledWith(denied);
  });

  it("returns 502 when the API is unreachable", async () => {
    serverApiFetch.mockRejectedValue(new Error("down"));
    const res = await GET(new Request(url), ctx("2", "10"));
    expect(res.status).toBe(502);
    expect(await res.json()).toEqual({ error: "Couldn't reach the server." });
  });
});
