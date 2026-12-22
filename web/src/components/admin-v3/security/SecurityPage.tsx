"use client";

import { useState } from "react";
import type { ReactNode } from "react";
import {
  AlertIcon,
  CheckCircleIcon,
  ClockIcon,
  DashboardIcon,
    DownloadIcon,
  EyeIcon,
  LockIcon,
  MonitorIcon,
  ShieldCheckIcon,
    ShieldIcon,
  UserIcon,
  UsersIcon,
    buttonVariants,
  cn,
} from "@kiwiply/ui";
import { DataTable, StatusChip, type Tone } from "@/components/app-v2/common";
import {
  AdminFilterBar,
  AdminHero,
  AdminLinkTile,
  AdminPanel,
  AdminStatTiles,
  AdminTable,
  type AdminColumn,
  AdminTabs,
  LivePill,
  RoleChip,
  SampleTag,
  StatusDot,
} from "../common";
import { useListQuery } from "@/lib/list-query";
// eslint-disable-next-line no-restricted-imports -- sample data stays on this page until E2E-A9.0 removes it (ADMIN-E2E-PLAN 3.5)
import {
  BLOCKED_IPS,
  PASSWORD_RESETS,
  POLICIES,
  ROLES_MATRIX,
  SECURITY_EVENTS,
  SECURITY_TILES as T,
  SESSIONS_SAMPLE,
  SUSPICIOUS_ALERTS,
  type Severity,
} from "../sample-data";

const SEV_TONE: Record<Severity, Tone> = { Low: "green", Medium: "amber", High: "coral" };
const SEV_DOT: Record<Severity, Tone> = { Low: "green", Medium: "blue", High: "coral" };

function SevChip({ s }: { s: Severity }) {
  return <StatusChip tone={SEV_TONE[s]}>{s}</StatusChip>;
}

const TABS = [
  { id: "overview", label: "Overview", icon: <DashboardIcon /> },
  { id: "roles", label: "Roles & Permissions", icon: <UserIcon /> },
  { id: "sessions", label: "Sessions", icon: <MonitorIcon /> },
  { id: "policies", label: "Policies", icon: <ShieldCheckIcon /> },
  { id: "support", label: "Support access", icon: <ShieldIcon /> },
];

/**
 * /admin/security (board 17 security). The original overview, roles, sessions and policies remain
 * illustrative until their own stories land. The Support access tab is live for Enterprise V2 X6.17:
 * it reads the audited break-glass grant log and exports only grant metadata.
 */
export default function SecurityPage() {
  const [tab, setTab] = useState("overview");
  return (
    <div className="mx-auto max-w-[1500px] space-y-4">
      <AdminHero
        title="Security"
        subtitle="Keep Kiwiply safe and secure: manage access, monitor activity, and enforce security policies."
        note="A safer Kiwiply for everyone!"
      />
      <p className="flex items-center gap-2 rounded-xl bg-v2-amber-soft px-3.5 py-2 text-[12.5px] text-v2-amber-ink">
        <SampleTag />
        The overview tabs still contain illustrative sample data. Support access below is live and audited.
      </p>
      <AdminStatTiles
        stats={[
          { label: "Active sessions", value: T.sessions.value, icon: <UsersIcon size={26} />, tone: "blue" },
          { label: "Failed login attempts", value: T.failed.value, icon: <ShieldCheckIcon size={26} />, tone: "green" },
          { label: "MFA adoption", value: T.mfa.value, icon: <LockIcon size={26} />, tone: "violet" },
          { label: "Access requests", value: T.requests.value, icon: <UserIcon size={26} />, tone: "amber" },
        ]}
      />
      <AdminTabs tabs={TABS} value={tab} onChange={setTab} ariaLabel="Security sections" />

      {tab === "overview" && <Overview />}
      {tab === "roles" && <Roles />}
      {tab === "sessions" && <Sessions />}
      {tab === "policies" && <Policies />}
      {tab === "support" && <BreakGlassLog />}
    </div>
  );
}

type BreakGlassStatus = "ACTIVE" | "EXPIRED" | "REVOKED";

interface BreakGlassGrantLog {
  id: number;
  orgId: number;
  organization: string;
  adminLogin: string;
  reason: string;
  projections: string[];
  createdAt: string;
  expiresAt: string;
  revokedAt: string | null;
  status: BreakGlassStatus;
}

const BREAK_GLASS_STATUS_TONE: Record<BreakGlassStatus, Tone> = { ACTIVE: "green", EXPIRED: "slate", REVOKED: "coral" };

function formatUtc(iso: string | null | undefined) {
  return iso ? `${iso.replace("T", " ").replace(/\.\d{3}Z$/, " UTC").replace("Z", " UTC")}` : "—";
}

function BreakGlassLog() {
  const list = useListQuery<BreakGlassGrantLog>("/api/admin/security/break-glass", {
    size: 20,
    sort: "createdAt,desc",
    filters: { status: undefined },
  });
  const params = new URLSearchParams();
  if (list.q.trim()) params.set("actor", list.q.trim());
  const status = Array.isArray(list.filters.status) ? list.filters.status[0] : list.filters.status;
  if (status) params.set("status", status);
  const exportHref = `/api/admin/security/break-glass/export${params.toString() ? `?${params.toString()}` : ""}`;
  const columns: AdminColumn<BreakGlassGrantLog>[] = [
    {
      key: "adminLogin",
      header: "Support admin",
      primary: true,
      render: (row) => <span className="font-semibold text-ink">{row.adminLogin}</span>,
    },
    {
      key: "organization",
      header: "Organization",
      sub: true,
      render: (row) => (
        <span className="block leading-tight">
          <span className="block truncate font-medium text-ink">{row.organization}</span>
          <span className="block text-[12px] text-v2-muted">Org #{row.orgId}</span>
        </span>
      ),
    },
    { key: "reason", header: "Reason", render: (row) => <span className="block max-w-[22rem] truncate" title={row.reason}>{row.reason}</span> },
    { key: "projections", header: "Projections", render: (row) => row.projections.join(", ") },
    { key: "createdAt", header: "Granted", render: (row) => formatUtc(row.createdAt) },
    { key: "expiresAt", header: "Expires", render: (row) => formatUtc(row.expiresAt) },
    {
      key: "status",
      header: "Status",
      render: (row) => <StatusDot status={row.status} tone={BREAK_GLASS_STATUS_TONE[row.status]} />,
    },
  ];

  return (
    <AdminPanel
      title="Break-glass support access"
      description="Live grant metadata for short-lived, reasoned support access. Tenant content is never shown here; grant, read, revoke and export actions are audited."
      right={<LivePill />}
    >
      <div className="space-y-3">
        <AdminFilterBar
          list={list}
          search={{ placeholder: "Search support admin", label: "Search support admin" }}
          filters={[{ name: "status", label: "Status", options: [{ value: "ACTIVE", label: "Active" }, { value: "EXPIRED", label: "Expired" }, { value: "REVOKED", label: "Revoked" }] }]}
          actions={
            <div className="flex flex-wrap items-center gap-2">
              <a href={exportHref} download="break-glass-grants.csv" className={buttonVariants("ghost", "sm")}>
                <DownloadIcon size={15} /> Export CSV
              </a>
              <a href="/admin/audit" className={buttonVariants("ghost", "sm")}>
                View admin audit
              </a>
            </div>
          }
        />
        <AdminTable<BreakGlassGrantLog>
          list={list}
          columns={columns}
          rowKey={(row) => row.id}
          label="Break-glass grants"
          what="break-glass grants"
          empty={{ title: "No support grants yet", description: "No audited break-glass grants match these filters." }}
        />
      </div>
    </AdminPanel>
  );
}

function Overview() {
  return (
    <>
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1.55fr)_minmax(0,1fr)]">
        <AdminPanel title="Recent security events" description="Latest security-related activity across the platform." right={<SampleTag />}>
          <DataTable
            inCard
            noActions
            minWidth={560}
            rows={SECURITY_EVENTS}
            rowKey={(r) => r.time + r.event}
            columns={[
              { key: "time", header: "TIME", className: "whitespace-nowrap" },
              { key: "event", header: "EVENT", primary: true, render: (r) => <span className="font-medium text-ink">{r.event}</span> },
              { key: "user", header: "USER" },
              { key: "details", header: "DETAILS" },
              {
                key: "severity",
                header: "SEVERITY",
                render: (r) => <StatusDot status={r.severity} tone={SEV_DOT[r.severity]} className="text-ink" />,
              },
            ]}
          />
        </AdminPanel>
        <AdminPanel title="Access control" description="Manage roles, permissions, and user access." right={<SampleTag />}>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-1 xl:grid-cols-2">
            <AdminLinkTile href="/admin/security" icon={<UsersIcon size={22} />} tone="violet" title="Role management" description="Create and manage roles and permissions." bordered />
            <AdminLinkTile href="/admin/security" icon={<UserIcon size={22} />} tone="green" title="Access requests" description="Review and approve access requests." bordered />
            <AdminLinkTile href="/admin/security" icon={<MonitorIcon size={22} />} tone="blue" title="Active sessions" description="View and revoke user sessions." bordered />
            <AdminLinkTile href="/admin/security" icon={<LockIcon size={22} />} tone="coral" title="Permission matrix" description="Manage fine-grained permissions." bordered />
          </div>
        </AdminPanel>
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <AdminPanel title="Suspicious activity alerts" description="Potential security risks and unusual activity." right={<SampleTag />}>
          <ul className="space-y-3">
            {SUSPICIOUS_ALERTS.map((a) => (
              <li key={a.title} className="flex items-center gap-3">
                <span className={cn("grid h-9 w-9 flex-none place-items-center rounded-lg", a.severity === "High" ? "bg-v2-coral-soft text-v2-coral-ink" : "bg-v2-amber-soft text-v2-amber-ink")}>
                  <AlertIcon size={18} />
                </span>
                <span className="min-w-0 flex-1 leading-tight">
                  <span className="block truncate text-[13px] font-semibold text-ink">{a.title}</span>
                  <span className="block truncate text-[12px] text-v2-muted">{a.detail}</span>
                </span>
                <span className="hidden flex-none text-[11.5px] text-v2-muted xl:block">{a.when}</span>
                <SevChip s={a.severity} />
              </li>
            ))}
          </ul>
        </AdminPanel>
        <AdminPanel title="Password reset logs" description="Recent password resets and recovery activity." right={<SampleTag />}>
          <DataTable
            inCard
            noActions
            minWidth={0}
            rows={PASSWORD_RESETS}
            rowKey={(r) => r.time + r.user}
            columns={[
              { key: "time", header: "TIME", className: "whitespace-nowrap" },
              { key: "user", header: "USER", primary: true },
              { key: "method", header: "METHOD" },
              { key: "status", header: "STATUS", render: (r) => <StatusChip tone={r.status === "Completed" ? "green" : "coral"}>{r.status}</StatusChip> },
            ]}
          />
        </AdminPanel>
        <AdminPanel title="Blocked IPs & failed attempts" description="IPs blocked for suspicious activity." right={<SampleTag />}>
          <DataTable
            inCard
            noActions
            minWidth={0}
            rows={BLOCKED_IPS}
            rowKey={(r) => r.ip}
            columns={[
              { key: "ip", header: "IP ADDRESS", primary: true, render: (r) => <span className="font-medium text-ink">{r.ip}</span> },
              { key: "attempts", header: "FAILED ATTEMPTS" },
              { key: "last", header: "LAST SEEN", className: "whitespace-nowrap" },
              { key: "status", header: "STATUS", render: (r) => <StatusChip tone={r.status === "Blocked" ? "coral" : "amber"}>{r.status}</StatusChip> },
            ]}
          />
        </AdminPanel>
      </div>
    </>
  );
}

function Roles() {
  return (
    <AdminPanel title="Roles & permissions" description="Who can do what across the platform." right={<SampleTag />}>
      <DataTable
        inCard
        noActions
        minWidth={560}
        rows={ROLES_MATRIX}
        rowKey={(r) => r.role}
        columns={[
          { key: "role", header: "Role", primary: true, render: (r) => <RoleChip role={r.role} /> },
          { key: "people", header: "People" },
          { key: "perms", header: "Permissions" },
        ]}
      />
    </AdminPanel>
  );
}

function Sessions() {
  return (
    <AdminPanel title="Active sessions" description="Signed-in devices. Revoke and force-logout arrive with Security." right={<SampleTag />}>
      <DataTable
        inCard
        noActions
        minWidth={560}
        rows={SESSIONS_SAMPLE}
        rowKey={(r) => r.user + r.started}
        columns={[
          { key: "user", header: "User", primary: true },
          { key: "device", header: "Device", render: (r) => <Cell icon={<MonitorIcon size={15} />}>{r.device}</Cell> },
          { key: "ip", header: "IP address" },
          { key: "started", header: "Started", render: (r) => <Cell icon={<ClockIcon size={15} />}>{r.started}</Cell> },
        ]}
      />
    </AdminPanel>
  );
}

function Policies() {
  return (
    <AdminPanel title="Security policies" description="How access is enforced today and what is planned." right={<SampleTag />}>
      <ul className="divide-y divide-v2-line/60">
        {POLICIES.map((p) => (
          <li key={p.name} className="flex items-center gap-3 py-3">
            <CheckCircleIcon size={18} className="flex-none text-v2-green" />
            <span className="min-w-0 flex-1">
              <span className="block text-[13.5px] font-semibold text-ink">{p.name}</span>
              <span className="block text-[12.5px] text-ink-soft">{p.value}</span>
            </span>
            <EyeIcon size={16} className="flex-none text-v2-muted" aria-hidden />
          </li>
        ))}
      </ul>
    </AdminPanel>
  );
}

function Cell({ icon, children }: { icon: ReactNode; children: ReactNode }) {
  return (
    <span className="inline-flex items-center gap-1.5">
      <span className="text-v2-muted">{icon}</span>
      {children}
    </span>
  );
}
