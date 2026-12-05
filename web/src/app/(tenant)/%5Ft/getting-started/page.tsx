import type { Metadata } from "next";
import GettingStartedPage from "@/components/ent/getting-started/GettingStartedPage";
import { EXT_STORE_URL } from "@/lib/extension-signal";
import { getTenant } from "@/lib/tenant";

/** Tenant first-run guide: the proxy requires a signed-in tenant session before this page renders. */
export const metadata: Metadata = { title: "Getting started", robots: { index: false, follow: false } };

export default async function TenantGettingStartedPage() {
  const t = await getTenant();
  if (t.kind !== "TENANT") return null; // the tenant layout already answered unknown/unavailable hosts
  return <GettingStartedPage name={t.tenant.displayName} logoUrl={t.tenant.branding?.logoUrl} installUrl={EXT_STORE_URL} />;
}
