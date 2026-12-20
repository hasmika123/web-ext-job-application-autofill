import { afterEach, describe, expect, it, vi } from "vitest";
import { MATCHING_EXPLAINER, fetchMatchingSettings, parseMatchingSettings, saveMatchingSettings } from "./matching-settings";

const good = {
  platformEnabled: true,
  enabled: false,
  licensed: { consultants: 2, total: 5, featureName: "AI job matching" },
};
const reply = (status: number, body: unknown) => vi.fn(async () => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } }));
afterEach(() => vi.unstubAllGlobals());

describe("matching settings client", () => {
  it("parses the API contract and refuses malformed answers", () => {
    expect(parseMatchingSettings(good)?.licensed).toEqual(good.licensed);
    expect(parseMatchingSettings({ ...good, enabled: "yes" })).toBeNull();
    expect(parseMatchingSettings({ ...good, licensed: {} })?.licensed.consultants).toBe(0);
    expect(parseMatchingSettings(null)).toBeNull();
  });

  it("reads the organization's route and maps denied and failed", async () => {
    const f = reply(200, good);
    vi.stubGlobal("fetch", f);
    expect((await fetchMatchingSettings(7)).kind).toBe("OK");
    expect((f.mock.calls[0] as unknown as [string])[0]).toBe("/api/orgs/7/org-settings/matching");
    vi.stubGlobal("fetch", reply(404, {}));
    expect(await fetchMatchingSettings(7)).toEqual({ kind: "DENIED" });
    vi.stubGlobal("fetch", reply(500, {}));
    expect(await fetchMatchingSettings(7)).toEqual({ kind: "FAILED" });
  });

  it("sends the switch and maps the platform gate", async () => {
    const f = reply(200, { ...good, enabled: true });
    vi.stubGlobal("fetch", f);
    expect((await saveMatchingSettings(7, { enabled: true })).kind).toBe("OK");
    const [url, init] = f.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe("/api/orgs/7/org-settings/matching");
    expect(init.method).toBe("PUT");
    expect(JSON.parse(String(init.body))).toEqual({ enabled: true });
    vi.stubGlobal("fetch", reply(409, { code: "MATCHING_PLATFORM_OFF" }));
    expect(await saveMatchingSettings(7, { enabled: true })).toEqual({ kind: "PLATFORM_OFF" });
  });

  it("explains the human-controlled review boundary", () => {
    expect(MATCHING_EXPLAINER).toContain("Consultants review their matches themselves");
    expect(MATCHING_EXPLAINER).toContain("never applies or submits");
  });
});
