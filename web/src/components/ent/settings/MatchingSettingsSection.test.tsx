// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ToastProvider } from "@kiwiply/ui";
import MatchingSettingsSection from "./MatchingSettingsSection";

type State = { platformEnabled: boolean; enabled: boolean; licensed: { consultants: number; total: number; featureName: string } };
let current: State;
let calls: { method: string; url: string; body: Record<string, unknown> | undefined }[];

const fresh = (): State => ({ platformEnabled: true, enabled: false, licensed: { consultants: 2, total: 5, featureName: "AI job matching" } });
const flush = () => act(async () => void (await new Promise((resolve) => setTimeout(resolve, 20))));
const puts = () => calls.filter((call) => call.method === "PUT");
const toggle = () => screen.getByRole("switch", { name: /nightly AI job matches/i });

beforeEach(() => {
  current = fresh();
  calls = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      const method = init.method ?? "GET";
      const body = init.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : undefined;
      calls.push({ method, url, body });
      if (method === "PUT" && body && typeof body.enabled === "boolean") current = { ...current, enabled: body.enabled };
      return new Response(JSON.stringify(current), { status: 200, headers: { "content-type": "application/json" } });
    }),
  );
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

async function mount() {
  render(
    <ToastProvider>
      <MatchingSettingsSection orgId={7} />
    </ToastProvider>,
  );
  await flush();
}

describe("Organization Settings: Matching", () => {
  it("reads the organization's switch, starts off, and shows licensed coverage", async () => {
    await mount();
    expect(calls[0]).toMatchObject({ method: "GET", url: "/api/orgs/7/org-settings/matching" });
    expect(screen.getByRole("heading", { name: "Matching" })).toBeTruthy();
    expect(toggle().getAttribute("aria-checked")).toBe("false");
    expect(screen.getByText("2 of 5 active consultants have AI job matching on their license.")).toBeTruthy();
  });

  it("autosaves the switch and offers Undo", async () => {
    await mount();
    fireEvent.click(toggle());
    await flush();
    expect(puts()).toEqual([{ method: "PUT", url: "/api/orgs/7/org-settings/matching", body: { enabled: true } }]);
    expect(toggle().getAttribute("aria-checked")).toBe("true");
    fireEvent.click(screen.getByRole("button", { name: "Undo" }));
    await flush();
    expect(puts().map((call) => call.body)).toEqual([{ enabled: true }, { enabled: false }]);
    expect(toggle().getAttribute("aria-checked")).toBe("false");
  });

  it("disables the switch while the platform master is off", async () => {
    current = { ...fresh(), platformEnabled: false };
    await mount();
    expect(screen.getByText("Not available on your plan yet. Contact support.")).toBeTruthy();
    expect(toggle().hasAttribute("disabled")).toBe(true);
    fireEvent.click(toggle());
    await flush();
    expect(puts()).toEqual([]);
  });

  it("draws nothing when the settings permission is denied", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => new Response("{}", { status: 404 })));
    await mount();
    expect(document.querySelector("[data-org-matching]")).toBeNull();
  });
});
