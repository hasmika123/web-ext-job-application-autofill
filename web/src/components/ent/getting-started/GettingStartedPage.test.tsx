// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import GettingStartedPage from "./GettingStartedPage";

afterEach(cleanup);

describe("GettingStartedPage: tenant first-run guide", () => {
  it("uses the tenant identity and walks through install, connect, profile, resume, and first fill", () => {
    const { container } = render(<GettingStartedPage name="Acme Staffing" logoUrl={null} installUrl="https://example.test/extension" />);

    expect(screen.getByRole("heading", { level: 1 }).textContent).toContain("Acme Staffing");
    expect(screen.getByText("You’re signed in to Acme Staffing")).toBeTruthy();
    expect(container.querySelectorAll("[data-guide-step]")).toHaveLength(5);
    expect(screen.getByRole("link", { name: /Install the extension/ }).getAttribute("href")).toBe("https://example.test/extension");
    expect(screen.getByRole("link", { name: /Connect the extension/ }).getAttribute("href")).toBe("/connect");
    expect(screen.getByRole("link", { name: /Profile/ }).getAttribute("href")).toBe("/w/consultant/profile");
    expect(screen.getByRole("link", { name: /Resumes/ }).getAttribute("href")).toBe("/w/consultant/resumes");
    expect(screen.getByRole("link", { name: /Find opportunities/ }).getAttribute("href")).toBe("/w/consultant/opportunities?tab=browse");
    expect(container.querySelector("[data-no-submit-note]")).toBeTruthy();
  });

  it("keeps the safety message and tenant branding in the page", () => {
    const { container } = render(<GettingStartedPage name="Beta Talent" logoUrl="/tenant-assets/logo?v=1" installUrl="https://example.test/extension" />);

    expect(screen.getByText(/never submits an application for you/i)).toBeTruthy();
    expect(container.querySelector('[data-tenant-logo="image"] img')?.getAttribute("alt")).toBe("Beta Talent");
    const html = container.querySelector("main")?.outerHTML ?? "";
    expect(html).not.toMatch(/#[0-9a-fA-F]{6}/);
    expect(html).toContain("var(--brand-");
  });
});
