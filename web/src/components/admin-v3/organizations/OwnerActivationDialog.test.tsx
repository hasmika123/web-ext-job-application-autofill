// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import OwnerActivationDialog from "./OwnerActivationDialog";

afterEach(cleanup);

describe("OwnerActivationDialog", () => {
  it("confirms the email-led activation without exposing a password or token", () => {
    render(
      <OwnerActivationDialog
        open
        ownerEmail="olivia@example.test"
        ownerAccount="CREATED"
        host="acme.kiwiply.com"
        expiresAt="2026-10-21T10:00:00Z"
        onClose={vi.fn()}
      />,
    );

    expect(screen.getByRole("status").textContent).toMatch(/activation email was queued/);
    expect(document.body.textContent).toMatch(/one-time link was sent to olivia@example.test/);
    expect(screen.getByText(/acme.kiwiply.com/)).toBeTruthy();
    expect(document.body.textContent).not.toMatch(/temporary password/i);
    expect(document.body.textContent).not.toMatch(/owner-key|Server-made|Zq7/);
  });
});
