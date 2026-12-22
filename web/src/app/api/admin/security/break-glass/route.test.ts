import { beforeEach, describe, expect, it, vi } from "vitest";

const serverApiFetch = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api", () => ({ serverApiFetch }));

import { GET as list } from "./route";
import { GET as exportCsv } from "./export/route";

const json = (body: unknown, status = 200, headers: Record<string, string> = {}) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", ...headers } });

beforeEach(() => serverApiFetch.mockReset());

describe("live break-glass log BFF", () => {
  it("translates the shared list query and preserves the total", async () => {
    serverApiFetch.mockResolvedValue(json([{ id: 91 }], 200, { "x-total-count": "4" }));
    const response = await list(new Request("http://localhost:3200/api/admin/security/break-glass?q=support-admin&status=ACTIVE&page=1&size=10&evil=1"));

    expect(await response.json()).toEqual({ items: [{ id: 91 }], total: 4, page: 1, size: 10 });
    expect(serverApiFetch).toHaveBeenCalledWith("/api/admin/security/break-glass?actor=support-admin&status=ACTIVE&page=1&size=10");
  });

  it("forwards only supported filters to the audited CSV export", async () => {
    serverApiFetch.mockResolvedValue(new Response("grant_id\n91\n", { status: 200, headers: { "content-type": "text/csv" } }));
    const response = await exportCsv(new Request("http://localhost:3200/api/admin/security/break-glass/export?q=support-admin&status=REVOKED&evil=1"));

    expect(response.status).toBe(200);
    expect(serverApiFetch).toHaveBeenCalledWith("/api/admin/security/break-glass/export?actor=support-admin&status=REVOKED");
  });

  it("passes API refusals through", async () => {
    serverApiFetch.mockResolvedValue(json({ detail: "Forbidden", code: "ACCESS_DENIED" }, 403));
    const response = await list(new Request("http://localhost:3200/api/admin/security/break-glass"));

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ code: "ACCESS_DENIED", error: "Forbidden" });
  });
});
