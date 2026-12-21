import { expect, test, type Page } from "@playwright/test";

/**
 * Artifact 6.3: a Marketing Manager reviews and approves a pending request.
 * This runs against the existing demo browser seam (Next + the stateful mock API),
 * so it verifies the user-visible flow without claiming a live Spring/MySQL run.
 */
const base = `http://acme.localhost:${process.env.E2E_PORT ?? 3100}`;

async function signIn(page: Page) {
  await page.goto(`${base}/login`);
  await page.fill('input[name="username"]', "sarah@acme.com");
  await page.fill('input[name="password"]', "demo1234");
  await page.click('button[type="submit"]');
  await page.waitForURL((url) => !url.pathname.startsWith("/login"));
}

test.describe("Marketing Manager approvals journey", () => {
  test("reviews and approves a pending request", async ({ page }) => {
    await signIn(page);
    await page.goto(`${base}/w/marketing-mgmt/approvals`);

    const approvals = page.locator("[data-mgmt-approvals]");
    await expect(approvals).toHaveAttribute("data-status", "ready");
    await expect(approvals.getByRole("heading", { name: /Pending requests \(2\)/ })).toBeVisible();

    const title = "Assign Anika Rao to Senior React Developer";
    const request = approvals.locator("li").filter({ hasText: title });
    await expect(request).toBeVisible();
    await request.getByRole("button", { name: title }).click();

    const detail = page.getByRole("dialog", { name: title });
    await expect(detail).toContainText("Strong React and TypeScript match.");
    await detail.getByLabel("Decision note").fill("Reviewed in the manager approval journey.");
    await detail.getByRole("button", { name: "Approve" }).click();

    await expect(detail).toHaveCount(0);
    await expect(approvals.getByRole("heading", { name: /Pending requests \(1\)/ })).toBeVisible();
    await expect(approvals.locator("li").filter({ hasText: title })).toHaveCount(0);

    await approvals.getByRole("tab", { name: "Decided" }).click();
    await expect(approvals.getByRole("heading", { name: /Decision history \(2\)/ })).toBeVisible();
    const decided = approvals.locator("li").filter({ hasText: title });
    await expect(decided).toContainText("Approved");
    await decided.getByRole("button", { name: title }).click();
    await expect(page.getByRole("dialog", { name: title })).toContainText("Decided by Sarah Chen.");
  });
});
