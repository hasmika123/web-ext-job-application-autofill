import type { Metadata } from "next";
import { redirect } from "next/navigation";
import DashboardPage from "@/components/ent/dashboard/DashboardPage";
import ReportsPage from "@/components/ent/reports/ReportsPage";
import IntegrationsPage from "@/components/ent/integrations/IntegrationsPage";
import { accountsPageFor } from "@/components/ent/accounts-ws/registry";
import { marketingPageFor, marketingRedirect } from "@/components/ent/marketer-ws/registry";
import { mgmtPageFor } from "@/components/ent/mgmt-ws/registry";
import { ComingSoon, NotYourRole } from "@/components/ent/shell/ShellStates";
import { getTenantSession } from "@/lib/ent/tenant-session";
import { catchAllPage } from "@/lib/ent/shell";
import { can } from "@/lib/ent/workspaces";

/**
 * Every menu page that has no page of its own yet (X2.16): the sidebar must never lead to a 404. A page the member's menu lists
 * renders "This page is on the way" (with the bee); a path their menu does not list is "This isn't part of your role" (the API
 * is the real gate, this only avoids showing a page that is not theirs). Real pages are plain sibling folders and win over this.
 *
 * The Admin workspace's own home (`/w/admin`, no slug) is the Organization Dashboard (X2.17): it needs `dashboard.view_org`
 * (the API answers the same gate), and an Admin member without it keeps the "on the way" home.
 */
/** The tab title is the org's, never Kiwiply's: an absolute "{page} · {org}" (the layout's title template would not apply to this segment's fallback). */
export async function generateMetadata({ params }: { params: Promise<{ workspace: string; slug?: string[] }> }): Promise<Metadata> {
  const { workspace, slug } = await params;
  const session = await getTenantSession();
  const robots = { index: false, follow: false };
  if (session.kind !== "OK") return { robots };
  const hit = catchAllPage(session.me, workspace, slug ?? []);
  const page = workspace === "admin" && (slug ?? []).length === 0 ? "Dashboard" : hit.kind === "page" ? hit.title : null;
  const org = session.me.org.displayName;
  return { title: { absolute: page ? `${page} · ${org}` : org }, robots };
}

export default async function WorkspaceCatchAll({ params, searchParams }: { params: Promise<{ workspace: string; slug?: string[] }>; searchParams?: Promise<Record<string, string | string[] | undefined>> }) {
  const { workspace, slug } = await params;
  const session = await getTenantSession();
  if (session.kind !== "OK") return null; // the layout already showed the matching panel
  const { me } = session;
  const initialSearch = workspace === "marketing-mgmt" && searchParams ? await searchParams : undefined;
  const hit = catchAllPage(me, workspace, slug ?? []);
  if (hit.kind === "page" && workspace === "admin" && (slug ?? []).length === 0 && can(me, "dashboard.view_org") && me.org.id) {
    const nav = me.workspaces.find((w) => w.key === "admin")?.nav ?? [];
    const hrefOf = (key: string) => nav.find((n) => n.key === key)?.href ?? null;
    return (
      <DashboardPage
        orgId={me.org.id}
        orgName={me.org.displayName}
        auditHref={hrefOf("audit")}
        applicationsHref={hrefOf("applications")}
        employeesHref={hrefOf("employees")}
        invitationsHref={hrefOf("employees") ? `${hrefOf("employees")}?tab=invitations` : null}
      />
    );
  }
  if (hit.kind === "page" && workspace === "admin" && (slug ?? []).length === 1 && slug?.[0] === "reports" && can(me, "reports.view") && me.org.id) {
    // Reports is the Administration workspace's page only; the other workspaces' Reports entries keep "on the way" (their own scopes, their own phase).
    return <ReportsPage orgId={me.org.id} orgName={me.org.displayName} />;
  }
  if (hit.kind === "page" && workspace === "admin" && (slug ?? []).length === 1 && slug?.[0] === "integrations" && can(me, "integrations.manage") && me.org.id) {
    return <IntegrationsPage orgId={me.org.id} orgName={me.org.displayName} canManage />;
  }
  if (workspace === "marketing") {
    // pages merged into tabs in the UI refresh (Phase 1): the old addresses open their tab
    const to = marketingRedirect(slug ?? []);
    if (to) redirect(to);
  }
  if (hit.kind === "page" && workspace === "marketing") {
    // The Marketing workspace's real pages (one folder each under components/ent/marketer-ws); the rest keep "on the way".
    const page = marketingPageFor(me, slug ?? []);
    if (page) return page;
  }
  if (hit.kind === "page" && workspace === "accounts") {
    // The Accounts workspace's real pages (Home, Contacts, Requirements); Submissions and Offers keep "on the way".
    const page = accountsPageFor(me, slug ?? []);
    if (page) return page;
  }
  if (hit.kind === "page" && workspace === "marketing-mgmt") {
    const page = mgmtPageFor(me, slug ?? [], initialSearch);
    if (page) return page;
  }
  if (hit.kind === "page") return <ComingSoon title={hit.title} />;
  const other = me.workspaces.find((w) => w.home === me.landing) ?? me.workspaces[0];
  return <NotYourRole switchTo={other ? { label: other.label, href: other.home } : null} />;
}
