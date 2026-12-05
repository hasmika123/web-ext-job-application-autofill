import { expect, test, type Page } from "@playwright/test";

/**
 * Artifact audit 1.4: the first-run guide is available after tenant sign-in and leads the user to the existing connection
 * handoff. The install link is intentionally asserted as an install-required state because a browser test cannot install the
 * extension itself.
 */
const base = `http://acme.localhost:${process.env.E2E_PORT ?? 3100}`;

async function signIn(page: Page, login: string) {
  await page.goto(`${base}/login`);
  await page.fill('input[name="username"]', login);
  await page.fill('input[name="password"]', "demo1234");
  await page.click('button[type="submit"]');
  await page.waitForURL((url) => !url.pathname.startsWith("/login"));
}

test.describe("tenant getting-started guide", () => {
  test.use({ viewport: { width: 1280, height: 900 } });

  test("a signed-in organization user can follow install, connect, profile, resume, and first-fill guidance", async ({ page }) => {
    await signIn(page, "owner@acme.com");

    const response = await page.goto(`${base}/getting-started`);
    expect(response?.status()).toBe(200);
    await expect(page.locator("[data-getting-started]")).toBeVisible();
    await expect(page.locator("[data-getting-started-logo]")).toBeVisible();
    await expect(page.locator("[data-guide-step]")).toHaveCount(5);
    await expect(page.locator("[data-guide-step='1'] [data-getting-started-install]")).toHaveAttribute("href", /^https:/);
    await expect(page.locator("[data-guide-step='3'] [data-getting-started-connect]")).toHaveAttribute("href", "/connect");
    await expect(page.locator("[data-guide-step='4'] [data-getting-started-profile]")).toHaveAttribute("href", "/w/consultant/profile");
    await expect(page.locator("[data-guide-step='4'] [data-getting-started-resumes]")).toHaveAttribute("href", "/w/consultant/resumes");
    await expect(page.locator("[data-guide-step='5'] [data-getting-started-jobs]")).toHaveAttribute("href", "/w/consultant/opportunities?tab=browse");
    await expect(page.locator("[data-no-submit-note]")).toContainText("never submits an application");

    await page.locator("[data-getting-started-connect]").click();
    await page.waitForURL(`${base}/connect`);
    await expect(page.locator("[data-tenant-connect]")).toBeVisible();
  });
});
