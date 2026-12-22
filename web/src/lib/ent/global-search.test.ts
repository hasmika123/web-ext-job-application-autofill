import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { meTenantFor as untyped } from "../../../scripts/mock-me-tenant.mjs";
import { parseMeTenant } from "@/lib/ent/tenant-session-core";
import type { MeTenant } from "@/lib/ent/workspaces";
import { searchDirectory } from "@/lib/ent/global-search";

const meTenantFor = untyped as (host: string, login: string) => { body: unknown } | null;
const me = (login: string): MeTenant => parseMeTenant(meTenantFor("acme.localhost", login)!.body)!;

const reply = (body: unknown, status = 200) => ({ ok: status >= 200 && status < 300, status, json: async () => body }) as Response;

describe("tenant record search", () => {
  const fetchMock = vi.fn();

  beforeEach(() => {
    fetchMock.mockReset();
    fetchMock.mockImplementation(async (input: RequestInfo | URL) => {
      const path = new URL(String(input), "http://test.local").pathname;
      if (path.endsWith("/members")) return reply({ items: [{ id: 1, name: "Omar Haddad", workEmail: "omar@acme.test" }] });
      if (path.endsWith("/consultants")) return reply({ items: [{ id: 2, name: "Omar Consultant" }] });
      if (path.endsWith("/clients")) return reply({ items: [{ id: 3, name: "Omar Client" }] });
      if (path.endsWith("/jobs")) return reply({ items: [{ id: 4, title: "Omar Job" }] });
      return reply({ items: [] });
    });
    vi.stubGlobal("fetch", fetchMock);
  });

  afterEach(() => vi.unstubAllGlobals());

  it("uses the existing q-enabled list contracts and preserves each page's URL state", async () => {
    const hits = await searchDirectory(me("owner@acme.com"), "Omar");

    expect(hits.map((h) => h.label)).toEqual(["Omar Haddad", "Omar Consultant", "Omar Client", "Omar Job"]);
    expect(hits.map((h) => h.workspace)).toEqual([
      "Employees · Administration",
      "Consultants · Administration",
      "Clients · Administration",
      "Jobs · Administration",
    ]);
    expect(new URL(hits[0].href, "http://test.local").searchParams.get("q")).toBe("Omar Haddad");
    expect(new URL(hits[1].href, "http://test.local").searchParams.get("c")).toBe("2");
    expect(new URL(hits[2].href, "http://test.local").searchParams.get("client")).toBe("3");
    expect(new URL(hits[3].href, "http://test.local").searchParams.get("job")).toBe("4");
    expect(fetchMock.mock.calls.map(([input]) => new URL(String(input), "http://test.local").searchParams.get("q"))).toEqual(["Omar", "Omar", "Omar", "Omar"]);
    expect(fetchMock.mock.calls.map(([input]) => new URL(String(input), "http://test.local").searchParams.get("size"))).toEqual(["10", "10", "10", "10"]);
  });

  it("does not call record sources for a member whose filtered menu has no matching pages", async () => {
    expect(await searchDirectory(me("consultant@acme.com"), "Omar")).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("waits for the API's two-character minimum", async () => {
    expect(await searchDirectory(me("owner@acme.com"), "O")).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
