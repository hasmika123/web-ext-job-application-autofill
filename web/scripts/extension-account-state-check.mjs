#!/usr/bin/env node
/**
 * Browser proof for artifact point 1.5.
 *
 * This is deliberately a local extension check, not a production login test. It loads the
 * built Chrome extension in a throwaway profile, sends the same externally-connectable
 * KIWIPLY_CONNECT / KIWIPLY_SYNC messages used by /connect, and reads the real
 * chrome.storage.local state after every transition. The fixture server returns 401 for the
 * API routes so the failed-refresh/expired-session branch is exercised without contacting an
 * environment outside this process.
 *
 * Run from web/:
 *   npm run test:extension-account-state
 *
 * Build first when the unpacked output is absent or stale:
 *   npm run build --workspace job-autofill
 *
 * Set EXT_HEADED=1 to watch Chrome. Set EXT_DIR to use another unpacked build.
 */
import { chromium } from "@playwright/test";
import { createServer } from "node:http";
import { cpSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, "../..");
const port = Number(process.env.EXT_STATE_PORT ?? 3210);
const sourceExtension = resolve(process.env.EXT_DIR || join(root, "job-autofill/.output/chrome-mv3"));
const fixtureHost = "127.0.0.1";
const fixtureUrl = `http://${fixtureHost}:${port}/extension-account-state`;
const apiUrl = `http://${fixtureHost}:${port}`;
const timeoutMs = 15_000;

const results = [];
function pass(name, detail = "") {
  results.push({ name, ok: true, detail });
  console.log(`PASS  ${name}${detail ? `  (${detail})` : ""}`);
}
function fail(name, detail) {
  results.push({ name, ok: false, detail });
  throw new Error(`${name}${detail ? `: ${detail}` : ""}`);
}
function check(name, condition, detail = "") {
  if (!condition) fail(name, detail || "condition was false");
  pass(name, detail);
}

function fixtureServer() {
  const apiHits = [];
  const server = createServer((req, res) => {
    if (req.url?.startsWith("/api/")) {
      apiHits.push(req.url);
      // The extension's refresh path must see a real 401. The test never needs a real API.
      res.writeHead(401, { "content-type": "application/json", "cache-control": "no-store" });
      res.end(JSON.stringify({ error: "expired-test-session" }));
      return;
    }
    res.writeHead(200, { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" });
    res.end("<!doctype html><title>Extension account-state fixture</title><main>Local extension account-state fixture</main>");
  });
  return new Promise((resolveServer, reject) => {
    server.once("error", reject);
    server.listen(port, fixtureHost, () => resolveServer({ server, apiHits }));
  });
}

function copyExtension() {
  const manifestPath = join(sourceExtension, "manifest.json");
  if (!existsSync(manifestPath)) {
    throw new Error(`No built extension at ${sourceExtension}; run "npm run build --workspace job-autofill" first`);
  }
  const destination = mkdtempSync(join(tmpdir(), "kiwiply-account-state-extension-"));
  cpSync(sourceExtension, destination, { recursive: true });
  const destinationManifest = join(destination, "manifest.json");
  const manifest = JSON.parse(readFileSync(destinationManifest, "utf8"));
  manifest.externally_connectable ??= {};
  manifest.externally_connectable.matches = [
    ...new Set([...(manifest.externally_connectable.matches ?? []), `${apiUrl}/*`]),
  ];
  manifest.host_permissions = [...new Set([...(manifest.host_permissions ?? []), `${apiUrl}/*`])];
  writeFileSync(destinationManifest, JSON.stringify(manifest, null, 2));
  return destination;
}

async function launch(extensionDir) {
  const userData = mkdtempSync(join(tmpdir(), "kiwiply-account-state-profile-"));
  const context = await chromium.launchPersistentContext(userData, {
    channel: process.env.PW_CHANNEL || "chrome",
    headless: !process.env.EXT_HEADED,
    args: ["--enable-unsafe-extension-debugging"],
    ignoreDefaultArgs: ["--disable-extensions"],
    viewport: { width: 1440, height: 900 },
  });
  const cdp = await context.browser().newBrowserCDPSession();
  const installPage = context.waitForEvent("page", { timeout: 5_000 }).catch(() => null);
  const { id: extensionId } = await cdp.send("Extensions.loadUnpacked", { path: resolve(extensionDir) });
  let [worker] = context.serviceWorkers();
  if (!worker) worker = await context.waitForEvent("serviceworker", { timeout: 30_000 });
  return { context, worker, extensionId, installPage: await installPage, userData };
}

async function waitUntil(read, predicate, label) {
  const until = Date.now() + timeoutMs;
  let last;
  while (Date.now() < until) {
    last = await read();
    if (predicate(last)) return last;
    await new Promise((resolveWait) => setTimeout(resolveWait, 100));
  }
  throw new Error(`Timed out waiting for ${label}; last value: ${JSON.stringify(last)}`);
}

async function main() {
  const { server, apiHits } = await fixtureServer();
  const extensionDir = copyExtension();
  let context;
  try {
    ({ context, worker, extensionId, installPage, userData } = await launch(extensionDir));

    const installUrl = installPage?.url() || (await installPage?.waitForLoadState().then(() => installPage.url()).catch(() => "")) || "";
    // onInstalled is the first-run contract: a new install opens the standard personal site.
    check("first install opens the personal /connect route", installUrl.startsWith("https://kiwiply.com/connect"), installUrl || "no install tab observed");
    if (installPage && !installPage.isClosed()) await installPage.close().catch(() => {});

    const page = context.pages().find((candidate) => !candidate.url().startsWith("chrome-extension://")) || (await context.newPage());
    await page.goto(fixtureUrl);

    const getStore = () => worker.evaluate(() => new Promise((resolveStore) => chrome.storage.local.get(null, resolveStore)));
    const setStore = (value) => worker.evaluate((next) => new Promise((resolveStore) => chrome.storage.local.set(next, resolveStore)), value);
    const clearStore = () => worker.evaluate(() => new Promise((resolveStore) => chrome.storage.local.clear(resolveStore)));
    const auth = () => worker.evaluate(() => new Promise((resolveAuth) => chrome.storage.local.get("trackingAuth", (o) => {
      const value = o.trackingAuth;
      resolveAuth(value && typeof value === "object" && value.access ? value : null);
    })));
    const hasKey = async (key) => (await getStore())[key] !== undefined;

    await clearStore();
    await setStore({ settings: { apiBaseUrl: apiUrl } });
    check("new profile starts with no connected account", !(await auth()));

    const sendExternal = (message) =>
      page.evaluate(
        ({ id, body }) =>
          new Promise((resolveMessage) => {
            const runtime = window.chrome?.runtime;
            if (!runtime?.sendMessage) {
              resolveMessage({ error: "page runtime messaging is unavailable" });
              return;
            }
            runtime.sendMessage(id, body, (response) => {
              const error = runtime.lastError?.message;
              resolveMessage({ response: response ?? null, error: error ?? null });
            });
          }),
        { id: extensionId, body: message },
      );

    const personal = { access: "personal-a-access", refresh: "personal-a-refresh", kind: "PERSONAL", userId: 101, email: "personal-a@example.test", username: "personal-a" };
    const acme = { access: "acme-access", refresh: "acme-refresh", kind: "ENTERPRISE", userId: 201, email: "member@example.test", orgId: 10, orgName: "Acme Staffing" };
    const beta = { access: "beta-access", refresh: "beta-refresh", kind: "ENTERPRISE", userId: 202, email: "member@example.test", orgId: 20, orgName: "Beta Talent" };

    async function connect(tokens) {
      const response = await sendExternal({ type: "KIWIPLY_CONNECT", tokens });
      check(`connect ${tokens.kind === "PERSONAL" ? "personal" : tokens.orgName}`, response.error === null && response.response?.ok === true, JSON.stringify(response));
      await waitUntil(auth, (value) => value?.access === tokens.access, `stored ${tokens.kind} session`);
    }

    async function seedAccountData(orgId, owner) {
      const current = await getStore();
      await setStore({
        bio: { firstName: "Old", lastName: owner, email: `${owner}@example.test` },
        resumes: [{ id: `resume-${owner}`, label: `${owner} resume` }],
        fieldCache: { [`${owner}-question`]: "old answer" },
        answerCache: { [`${owner}-question`]: "old answer" },
        trackingPending: { [String(orgId)]: { owner } },
        [`ws:${orgId}:assignedJobs`]: [{ id: 1, title: `${owner} job` }],
        learnedAnswersOwner: `uid:${owner}`,
        settings: {
          ...(current.settings ?? {}),
          account: { kind: "ENTERPRISE", orgId, name: owner, consultant: true, marketer: false },
          plan: "PRO",
          lastResumeId: `resume-${owner}`,
          __profileVersion: `version-${owner}`,
        },
      });
    }

    async function openDrawer() {
      await page.evaluate((id) => {
        document.getElementById("__kiwiply_account_state_drawer")?.remove();
        const host = document.createElement("div");
        host.id = "__kiwiply_account_state_drawer";
        const frame = document.createElement("iframe");
        frame.title = "Kiwiply";
        frame.src = `chrome-extension://${id}/panel.html`;
        frame.style.cssText = "position:fixed;inset:0 0 0 auto;width:400px;height:100vh;z-index:2147483647;border:0;background:#fff";
        host.appendChild(frame);
        document.body.appendChild(host);
      }, extensionId);
      return page.frameLocator('iframe[title="Kiwiply"]');
    }

    const drawer = await openDrawer();
    await drawer.getByRole("button", { name: /Sign in on kiwiply\.com/i }).waitFor({ state: "attached", timeout: timeoutMs });
    pass("no-account drawer shows the personal sign-in entry point");

    await connect(personal);
    await drawer.getByRole("button", { name: /Connected account: Personal/i }).waitFor({ state: "attached", timeout: timeoutMs });
    pass("personal account is visibly identified in the drawer");

    await seedAccountData(1, "101");
    await connect(acme);
    await waitUntil(() => getStore(), (store) => store.bio === undefined && store.resumes === undefined && store.answerCache === undefined && store["ws:1:assignedJobs"] === undefined, "personal cache removal");
    check("personal to enterprise clears the old profile, resumes, answers, and workspace cache", !(await hasKey("bio")) && !(await hasKey("resumes")) && !(await hasKey("answerCache")) && !(await hasKey("ws:1:assignedJobs")));
    await drawer.getByRole("button", { name: /Connected account: Acme Staffing/i }).waitFor({ state: "attached", timeout: timeoutMs });
    pass("enterprise account is visibly identified in the drawer");

    await seedAccountData(10, "201");
    await connect(beta);
    await waitUntil(() => getStore(), (store) => store.bio === undefined && store.resumes === undefined && store.answerCache === undefined && store["ws:10:assignedJobs"] === undefined, "organization cache removal");
    check("switching enterprise organizations clears the previous organization cache", !(await hasKey("bio")) && !(await hasKey("resumes")) && !(await hasKey("answerCache")) && !(await hasKey("ws:10:assignedJobs")));
    await drawer.getByRole("button", { name: /Connected account: Beta Talent/i }).waitFor({ state: "attached", timeout: timeoutMs });
    pass("the second enterprise account is visibly identified in the drawer");

    const signedOut = await sendExternal({ type: "KIWIPLY_SYNC", event: "signedOut" });
    check("web disconnect is acknowledged", signedOut.error === null && signedOut.response?.ok === true, JSON.stringify(signedOut));
    await waitUntil(auth, (value) => !value, "disconnect session clear");
    check("disconnect clears the active session and account-bound mirror", !(await hasKey("trackingAuth")) && !(await hasKey("bio")) && !(await hasKey("resumes")) && !(await hasKey("answerCache")));
    await drawer.getByRole("button", { name: /Sign in on kiwiply\.com/i }).waitFor({ state: "attached", timeout: timeoutMs });
    pass("disconnected drawer returns to the personal sign-in entry point");

    await connect(beta);
    await seedAccountData(20, "202");
    await connect({ ...beta, access: "expired-access", refresh: "expired-refresh" });
    await setStore({ settings: { ...(await getStore()).settings, apiBaseUrl: apiUrl } });
    await openDrawer();
    await waitUntil(auth, (value) => !value, "expired-session refresh failure");
    check("an expired session with a rejected refresh token is cleared", !(await auth()), apiHits.join(", "));
    await page.evaluate(() => document.getElementById("__kiwiply_account_state_drawer")?.remove());

    await connect(personal);
    await waitUntil(() => getStore(), (store) => store.bio === undefined && store.resumes === undefined && store.answerCache === undefined && store["ws:20:assignedJobs"] === undefined, "reconnect cache removal");
    check("reconnecting a different account after expiry cannot reuse stale enterprise data", !(await hasKey("bio")) && !(await hasKey("resumes")) && !(await hasKey("answerCache")) && !(await hasKey("ws:20:assignedJobs")));
    pass("reconnect returns to the personal account");
  } finally {
    if (context) await context.close().catch(() => {});
    rmSync(extensionDir, { recursive: true, force: true });
    // The user-data directory is explicitly throwaway; it contains only this run's Chrome profile.
    if (typeof userData === "string") rmSync(userData, { recursive: true, force: true });
    await new Promise((resolveClose) => server.close(() => resolveClose()));
  }
  const failed = results.filter((result) => !result.ok);
  if (failed.length) throw new Error(`${failed.length} account-state checks failed`);
  console.log(`ACCOUNT_STATE ${results.length} passed`);
}

let worker;
let extensionId;
let installPage;
let userData;

main().catch((error) => {
  console.error(`ACCOUNT_STATE FAIL  ${error.stack || error}`);
  process.exitCode = 1;
});
