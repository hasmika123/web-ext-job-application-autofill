import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import TailorPanel from "./TailorPanel";

const application = {
  id: 7,
  company: "Acme Systems",
  roleTitle: "Backend Engineer",
  jobDescription: "Build reliable services and improve the team's delivery pipeline.",
  status: "APPLIED",
};

const response = (body: unknown, status = 200): Response =>
  ({ ok: status >= 200 && status < 300, status, json: vi.fn().mockResolvedValue(body) }) as unknown as Response;

beforeEach(() => {
  vi.stubGlobal("fetch", vi.fn());
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

describe("TailorPanel", () => {
  it("loads an application, reviews checked server changes, and saves only the kept refs", async () => {
    const fetchMock = vi.mocked(fetch);
    fetchMock
      .mockResolvedValueOnce(response({ items: [application] }))
      .mockResolvedValueOnce(
        response({
          proposal: {
            proposalId: 19,
            resumeId: 42,
            label: "Backend SWE — Acme Systems",
            changes: [
              { ref: "e0b1", section: "Experience", before: "Led migration", after: "Led a reliable migration" },
              { ref: "summary", section: "Summary", before: "Backend engineer", after: "Backend engineer focused on delivery" },
            ],
            suggestions: ["Add a metric if true"],
          },
        }),
      )
      .mockResolvedValueOnce(response({ resumeId: 88, label: "Backend SWE — Acme Systems" }, 201));
    const onCreated = vi.fn();

    render(<TailorPanel resumeId={42} resumeLabel="Backend SWE" onCreated={onCreated} />);
    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith("/api/applications?size=50&archived=false"));
    await waitFor(() => expect(screen.getByRole("button", { name: /Acme Systems/ })).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: /Acme Systems/ }));
    fireEvent.click(screen.getByRole("button", { name: "Generate tailored changes" }));

    await waitFor(() => expect(screen.getByRole("heading", { name: "Review tailored changes" })).toBeTruthy());
    expect(screen.getByText("Led a reliable migration")).toBeTruthy();
    expect(screen.getByText(/Add a metric if true/)).toBeTruthy();

    const changes = screen.getByRole("list", { name: "Proposed changes" });
    fireEvent.click(within(changes).getAllByRole("checkbox")[0]);
    fireEvent.click(screen.getByRole("button", { name: "Save as new resume (1)" }));

    await waitFor(() => expect(onCreated).toHaveBeenCalledWith(88));
    expect(fetchMock.mock.calls[0][0]).toBe("/api/applications?size=50&archived=false");
    expect(fetchMock.mock.calls[1][0]).toBe("/api/applications/7/tailor");
    expect(JSON.parse(String(fetchMock.mock.calls[1][1]?.body))).toEqual({ resumeId: 42 });
    expect(fetchMock.mock.calls[2][0]).toBe("/api/tailor/19/apply");
    expect(JSON.parse(String(fetchMock.mock.calls[2][1]?.body))).toEqual({
      keep: ["summary"],
      label: "Backend SWE — Acme Systems",
      applicationId: 7,
    });
  });

  it("explains when an application has no full job description and keeps generation disabled", async () => {
    const fetchMock = vi.mocked(fetch);
    fetchMock.mockResolvedValueOnce(response({ items: [{ ...application, jobDescription: null }] }));

    render(<TailorPanel resumeId={42} resumeLabel="Backend SWE" onCreated={vi.fn()} />);
    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith("/api/applications?size=50&archived=false"));
    await waitFor(() => expect(screen.getByRole("button", { name: /Acme Systems/ })).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: /Acme Systems/ }));

    expect(screen.getByText("Add the full job description to this application before tailoring.")).toBeTruthy();
    expect((screen.getByRole("button", { name: "Generate tailored changes" }) as HTMLButtonElement).disabled).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});
