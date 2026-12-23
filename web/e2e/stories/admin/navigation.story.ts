import { test, expect, narrate } from "../_support/story";
import { shellReady } from "./_helpers";

/**
 * Admin menu slugs whose page is built (components/ent/**; Reports via the catch-all). Everything else in the menu renders "This page is on
 * the way". Invitations, Departments and Policies are no longer menu rows: they are tabs of Employees, Teams & Departments and Settings.
 */
const BUILT = ["", "employees", "teams", "roles", "consultants", "resumes", "marketing-assignments", "jobs", "applications", "interviews", "clients", "placements", "reports", "branding", "settings", "audit", "billing", "licenses", "usage", "domains", "subscription"];

test("ADM-05 Org admin walks the Administration menu: built pages open, unbuilt ones say 'on the way'", async ({ as }) => {
  const { page, go } = await as("sarah");
  await go("/w/admin");
  await shellReady(page);
  await narrate(page, "Sarah reads her Administration menu");
  const links = page.locator("[data-shell-sidebar] a[data-nav-item]");
  await expect(links.first()).toBeVisible();
  const all = await links.evaluateAll((as) => as.map((a) => (a as HTMLAnchorElement).getAttribute("href")!));
  const hrefs = [...new Set(all.filter((h) => h.startsWith("/w/admin")).map((h) => h.split("#")[0].split("?")[0]))];
  expect(hrefs.length).toBeGreaterThan(10);
  expect(hrefs).toContain("/w/admin/employees");
  expect(hrefs).toContain("/w/admin/roles");

  const origin = new URL(page.url()).origin;
  const onTheWay: string[] = [];
  for (const href of hrefs) {
    const slug = href.replace(/^\/w\/admin\/?/, "");
    await narrate(page, `Opening ${href}`, 400);
    const res = await page.goto(`${origin}${href}`);
    expect(res?.status(), href).toBe(200); // the sidebar never leads to a 404
    if (BUILT.includes(slug)) {
      await expect(page.locator("[data-coming-soon]"), `${href} is built`).toHaveCount(0);
    } else {
      await expect(page.locator("[data-coming-soon]"), href).toBeVisible();
      onTheWay.push(href);
    }
  }
  await narrate(page, `Pages still on the way: ${onTheWay.length}`);
  expect(onTheWay).toEqual([]);
});

test("ADM-06 Org admin opens the built Billing & Invoices page from the menu", async ({ as }) => {
  const { page, go } = await as("sarah");
  await go("/w/admin");
  await shellReady(page);
  const target = page.locator('[data-shell-sidebar] a[data-nav-item="billing"]').first();
  await expect(target).toBeVisible();
  await expect(target).not.toHaveAttribute("data-nav-soon", "true");
  await narrate(page, "Sarah opens Billing & Invoices from the sidebar");
  await target.click();
  await expect(page).toHaveURL(/\/w\/admin\/billing$/);
  await expect(page.locator("[data-billing-page]")).toBeVisible();
  await expect(page.locator("[data-coming-soon]")).toHaveCount(0);
  await narrate(page, "Billing is a real read-only page, not a placeholder");
});

test("ADM-07 A consultant and a marketing specialist are told Administration is not part of their role", async ({ as }) => {
  for (const who of ["anika", "omar"] as const) {
    const { page, go } = await as(who);
    for (const path of ["/w/admin", "/w/admin/roles", "/w/admin/employees"]) {
      await go(path);
      await narrate(page, `${who} types ${path} into the address bar`, 500);
      await expect(page.locator("[data-not-your-role]").first()).toBeVisible({ timeout: 30_000 });
      await expect(page.getByText("This isn't part of your role").first()).toBeVisible();
      await expect(page.locator("[data-employees-page], [data-roles-page], [data-dashboard]")).toHaveCount(0);
    }
  }
});
