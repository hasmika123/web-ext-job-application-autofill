/**
 * The tenant-shell record search (artifact 6.9 / enterprise shell 16 s2.1).
 *
 * This is deliberately a thin coordinator over the list endpoints that already
 * exist. The API remains the permission gate; the shell only calls a source when
 * the member's filtered menu exposes the matching page, and it never searches a
 * second, broader data source.
 */
import type { SearchHit } from "@/lib/ent/shell";
import type { MeTenant } from "@/lib/ent/workspaces";
import { DEFAULT_QUERY as MEMBER_DEFAULT_QUERY, membersApi } from "@/lib/ent/members";
import { DEFAULT_QUERY as CONSULTANT_DEFAULT_QUERY, consultantsApi } from "@/lib/ent/consultants";
import { DEFAULT_QUERY as CLIENT_DEFAULT_QUERY, clientsApi } from "@/lib/ent/clients";
import { DEFAULT_QUERY as JOB_DEFAULT_QUERY, jobsApi } from "@/lib/ent/jobs";

const MIN_SEARCH = 2;
const RESULT_LIMIT = 8;
const PER_SOURCE_LIMIT = 5;
const SOURCE_PAGE_SIZE = 10;

type SearchPage = { href: string; workspace: string };

function pageFor(me: MeTenant, key: string): SearchPage | null {
  for (const workspace of me.workspaces) {
    const item = workspace.nav.find((nav) => nav.key === key);
    if (item) return { href: item.href, workspace: workspace.label };
  }
  return null;
}

function withQuery(href: string, key: string, value: string): string {
  const [withoutHash, hash] = href.split("#", 2);
  const [path, rawQuery] = withoutHash.split("?", 2);
  const query = new URLSearchParams(rawQuery ?? "");
  query.set(key, value);
  return `${path}?${query.toString()}${hash ? `#${hash}` : ""}`;
}

function hit(page: SearchPage, kind: string, id: number, label: string, queryKey: string, queryValue: string): SearchHit | null {
  const clean = label.trim();
  if (!clean) return null;
  return {
    key: `record:${kind}:${id}`,
    label: clean,
    workspace: `${kind} · ${page.workspace}`,
    href: withQuery(page.href, queryKey, queryValue),
  };
}

function relevance(label: string, query: string): number {
  const text = label.toLowerCase();
  if (text === query) return 4;
  if (text.startsWith(query)) return 3;
  if (text.split(/[\s&/]+/).some((word) => word.startsWith(query))) return 2;
  return text.includes(query) ? 1 : 0;
}

async function safe<T>(load: () => Promise<T>): Promise<T | null> {
  try {
    return await load();
  } catch {
    // The shell still shows page hits when one optional record source is unavailable.
    return null;
  }
}

/** Search the existing directory/list contracts for records the member can already open. */
export async function searchDirectory(me: MeTenant, query: string, limit = RESULT_LIMIT): Promise<SearchHit[]> {
  const q = query.trim();
  if (q.length < MIN_SEARCH || limit <= 0) return [];

  const sources: Promise<SearchHit[]>[] = [];
  const employees = pageFor(me, "employees");
  if (employees) {
    sources.push(
      safe(() => membersApi.list(me.org.id, { ...MEMBER_DEFAULT_QUERY, q, size: SOURCE_PAGE_SIZE })).then((result) =>
        result?.ok
          ? result.data.items.slice(0, PER_SOURCE_LIMIT).flatMap((row) => {
              const label = row.name?.trim() || row.workEmail?.trim() || "";
              const value = row.name?.trim() || row.workEmail?.trim() || q;
              const item = hit(employees, "Employees", row.id, label, "q", value);
              return item ? [item] : [];
            })
          : [],
      ),
    );
  }

  const consultants = pageFor(me, "consultants");
  if (consultants) {
    sources.push(
      safe(() => consultantsApi.list(me.org.id, { ...CONSULTANT_DEFAULT_QUERY, q, size: SOURCE_PAGE_SIZE })).then((result) =>
        result?.ok
          ? result.data.items.slice(0, PER_SOURCE_LIMIT).flatMap((row) => {
              const item = hit(consultants, "Consultants", row.id, row.name, "c", String(row.id));
              return item ? [item] : [];
            })
          : [],
      ),
    );
  }

  const clients = pageFor(me, "clients");
  if (clients) {
    sources.push(
      safe(() => clientsApi.list(me.org.id, { ...CLIENT_DEFAULT_QUERY, q, size: SOURCE_PAGE_SIZE })).then((result) =>
        result?.ok
          ? result.data.items.slice(0, PER_SOURCE_LIMIT).flatMap((row) => {
              const item = hit(clients, "Clients", row.id, row.name, "client", String(row.id));
              return item ? [item] : [];
            })
          : [],
      ),
    );
  }

  const jobs = pageFor(me, "jobs");
  if (jobs) {
    sources.push(
      safe(() => jobsApi.list(me.org.id, { ...JOB_DEFAULT_QUERY, q, size: SOURCE_PAGE_SIZE })).then((result) =>
        result?.ok
          ? result.data.items.slice(0, PER_SOURCE_LIMIT).flatMap((row) => {
              const item = hit(jobs, "Jobs", row.id, row.title, "job", String(row.id));
              return item ? [item] : [];
            })
          : [],
      ),
    );
  }

  const records = (await Promise.all(sources)).flat();
  return records
    .map((item, order) => ({ item, order, score: relevance(item.label, q.toLowerCase()) }))
    .sort((a, b) => b.score - a.score || a.order - b.order)
    .slice(0, limit)
    .map(({ item }) => item);
}
