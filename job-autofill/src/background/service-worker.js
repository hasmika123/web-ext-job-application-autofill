/* service-worker.js — install hook + the answer-drafting backend + the application
 * tracker (Phase 3.2).
 *
 *  Drafting runs here (not in the content script) so it isn't blocked by a page's
 *  Content-Security-Policy and the API key never travels through page world.
 *  Answers are cached by normalized question text and REUSED when the same
 *  question appears again — the user writes/approves an answer once.
 *
 *  Application tracking also lives here: submission detection needs webNavigation
 *  (background-only) and must survive the post-submit navigation that tears down the
 *  page's content script. The tracking/sync/app-tracking libs attach to globalThis.JAF.
 */
// The tracking/sync/app-tracking/analytics libs are loaded by the WXT background
// entrypoint (`entrypoints/background.ts`) as ES side-effect imports BEFORE this file
// runs — they attach to globalThis.JAF, so `self.JAF.*` below is available. (Under WXT
// the background is bundled into one file; classic `importScripts` is no longer used.)

// The web app / API origins. kiwiply.com unless a DEVELOPMENT build published others on
// globalThis.JAF_BUILD (lib/hosts.ts, imported first by entrypoints/background.ts); a store build
// never does. Never hard-code another host here: a store build would ship it.
function buildWebOrigin() {
  const b = typeof self !== "undefined" && self.JAF_BUILD;
  return (b && typeof b.webOrigin === "string" && b.webOrigin) || "https://kiwiply.com";
}
function buildApiOrigin() {
  const b = typeof self !== "undefined" && self.JAF_BUILD;
  return (b && typeof b.apiOrigin === "string" && b.apiOrigin) || "https://api.kiwiply.com";
}

// Fire-and-forget analytics. NEVER pass PII — coarse params only (see analytics.js).
function track(name, params) {
  try { return self.JAF && self.JAF.analytics ? self.JAF.analytics.track(name, params) : Promise.resolve(); }
  catch (e) { return Promise.resolve(); }
}

chrome.runtime.onInstalled.addListener((details) => {
  // Upgrade from the Personal/<Org> workspace model: drop its two dead settings keys.
  try {
    const S = self.JAF && self.JAF.storage;
    if (S && S.migrateLegacyKeys) S.migrateLegacyKeys().catch(() => {});
  } catch (e) { /* best-effort; clearAccountData also removes them */ }
  if (details.reason === "install") {
    // Onboard on the web app: sign in / sign up there and connect the extension.
    chrome.tabs.create({ url: buildWebOrigin() + "/connect" });
  }
  track(details.reason === "install" ? "extension_install" : "extension_update", { reason: details.reason });
});

const ANSWER_KEY = "answerCache";
const normQ = (q) => String(q || "").toLowerCase().replace(/\s+/g, " ").replace(/[\s?:.!,;-]+$/g, "").trim();

function sGet(k) { return new Promise((res) => chrome.storage.local.get(k, (o) => res(o && o[k]))); }
function sSet(k, v) { return new Promise((res) => chrome.storage.local.set({ [k]: v }, () => res(true))); }

async function getCached(q) { const c = (await sGet(ANSWER_KEY)) || {}; return c[normQ(q)] || null; }
async function putCached(q, a) { const c = (await sGet(ANSWER_KEY)) || {}; c[normQ(q)] = a; await sSet(ANSWER_KEY, c); }

// One Anthropic messages call (BYO key). Returns { answer } or { error }.
async function callAnthropic(apiKey, system, user, maxTokens) {
  let res;
  try {
    res = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-api-key": apiKey,
        "anthropic-version": "2023-06-01",
        "anthropic-dangerous-direct-browser-access": "true",
      },
      body: JSON.stringify({
        model: "claude-sonnet-4-6",
        max_tokens: maxTokens || 400,
        system,
        messages: [{ role: "user", content: user }],
      }),
    });
  } catch (e) { return { error: String((e && e.message) || e) }; }
  if (!res.ok) { const t = await res.text().catch(() => ""); return { error: "API " + res.status + ": " + t.slice(0, 160) }; }
  const data = await res.json();
  const answer = (data.content || []).filter((b) => b.type === "text").map((b) => b.text).join("").trim();
  return { answer };
}

// Phase 12.4 — server AI is Pro. The API answers 402 PRO_REQUIRED, which `tracking.js` lifts
// onto `ApiError.code`. Everything that rides /api/ai/draft (drafting, field mapping, option
// picks) funnels its failures through here so one refusal reads the same everywhere. The message
// names the escape hatch, because there genuinely is one: a BYO key takes priority over the
// server path in every one of these functions.
const PRO_AI_MESSAGE = "Kiwiply AI is a Pro feature — upgrade, or add your own key.";
// Gap D1: an organization's account whose licence has no AI. The organization pays, so the advice is "ask your admin", never "upgrade".
const ORG_AI_MESSAGE = "AI help isn't part of your licence. Ask your organization's admin to add it.";

function aiFailure(e) {
  if (e && e.code === "FEATURE_NOT_LICENSED") {
    return { proRequired: true, notLicensed: true, error: ORG_AI_MESSAGE, upgradePath: null };
  }
  if (e && e.code === "PRO_REQUIRED") {
    // K7.6: carry the server-chosen upgrade path so the panel can link straight to the right plan.
    return { proRequired: true, error: PRO_AI_MESSAGE, upgradePath: e.upgrade && e.upgrade.path ? e.upgrade.path : null };
  }
  return { error: String((e && e.message) || e) };
}

async function draftAnswer(question, context) {
  const settings = (await sGet("settings")) || {};
  const cached = await getCached(question);             // reuse identical question
  if (cached) return { answer: cached, cached: true };

  // 1. Bring-your-own key → direct to Anthropic (takes priority; key never leaves the device).
  if (settings.llmEnabled && settings.apiKey) {
    const system =
      "You write concise, professional, first-person answers to job application questions, " +
      "grounded ONLY in the candidate background provided. 2-4 sentences. No preamble, no markdown, " +
      "no placeholders, and do not invent employers or facts not present in the background.";
    const user = "Question:\n" + question + "\n\nCandidate background:\n" + (context || "").slice(0, 6000) + "\n\nWrite the answer:";
    const r = await callAnthropic(settings.apiKey, system, user, 400);
    if (r.error) return r;
    if (r.answer) await putCached(question, r.answer);
    return { answer: r.answer };
  }

  // 2. Dossier server-side AI (opt-in + explicit consent + signed in). Metered on the
  //    server's key; the key never reaches the extension. See /api/ai/draft.
  if (settings.serverAiEnabled && settings.serverAiConsent && settings.apiBaseUrl && self.JAF && self.JAF.sync) {
    try {
      const provider = self.JAF.sync.providerFromSettings(settings, self.JAF.tracking.chromeTokenStore());
      if (await provider.isAuthenticated()) {
        const r = (await provider.aiDraft({ question, context, consent: true, task: "draft" })) || {};
        if (r.answer) { await putCached(question, r.answer); return { answer: r.answer }; }
        if (r.quotaExceeded) return { error: aiLimitMessage(r) + " Add your own key for unlimited drafting." };
        // disabled / consentRequired / empty → fall through to "off".
      }
    } catch (e) { return aiFailure(e); }
  }

  return { disabled: true };
}

function draftOutcome(r) {
  if (!r) return "error";
  if (r.cached) return "cached";
  if (r.answer) return "drafted";
  if (r.disabled) return "disabled";
  if (r.proRequired) return "pro_required"; // checked before `error`: it carries a message too
  if (r.error) return "error";
  return "other";
}

// --- AI option pick (JAF_PICK) --------------------------------------------------
// Constrained screening question: the model answers, but the FILL is only ever an
// option the page itself offers — fieldMap.matchOption validates the reply against
// the literal list (ambiguous/UNSURE ⇒ no answer). Cached per question+options.
const PICK_KEY = "pickCache";
const pickCacheKey = (q, options) => normQ(q) + "::" + (options || []).map(normQ).join("|").slice(0, 400);

async function pickAnswer(question, options, context) {
  const F = self.JAF && self.JAF.fieldMap;
  if (!F) return { error: "field-map core not loaded" };
  const opts = (Array.isArray(options) ? options : []).map((o) => String(o == null ? "" : o).slice(0, 80)).filter(Boolean).slice(0, 30);
  if (!question || opts.length < 2) return { error: "bad-question" };
  const cache = (await sGet(PICK_KEY)) || {};
  const ck = pickCacheKey(question, opts);
  if (cache[ck] && opts.indexOf(cache[ck]) !== -1) return { answer: cache[ck], cached: true };

  const settings = (await sGet("settings")) || {};
  const instruction =
    "Screening question from a job application:\n" + question +
    "\n\nOptions (choose ONE):\n" + opts.map((o) => "- " + o).join("\n") +
    "\n\nCandidate background:\n" + (context || "").slice(0, 6000) +
    "\n\nReply with EXACTLY one option from the list, verbatim, and nothing else. " +
    "If the background does not clearly determine the answer, reply UNSURE.";

  let raw = null;
  if (settings.llmEnabled && settings.apiKey) {
    const system =
      "You answer job-application screening questions by choosing from a fixed option list, " +
      "based ONLY on the candidate background. Reply with exactly one option verbatim, or UNSURE. " +
      "Never guess about demographics, legal status, or facts absent from the background.";
    const r = await callAnthropic(settings.apiKey, system, instruction, 100);
    if (r.error) return r;
    raw = r.answer;
  } else if (settings.serverAiEnabled && settings.serverAiConsent && settings.apiBaseUrl && self.JAF && self.JAF.sync) {
    try {
      const provider = self.JAF.sync.providerFromSettings(settings, self.JAF.tracking.chromeTokenStore());
      if (!(await provider.isAuthenticated())) return { disabled: true };
      const r = (await provider.aiDraft({ question: instruction, context: "", consent: true, task: "pick" })) || {};
      if (r.quotaExceeded) return { error: "quota" };
      raw = r.answer || null;
    } catch (e) { return aiFailure(e); }
  } else {
    return { disabled: true };
  }

  const answer = raw ? F.matchOption(raw, opts) : null;
  if (!answer) return { unsure: true };
  cache[ck] = answer;
  await sSet(PICK_KEY, cache);
  return { answer };
}

// --- AI field mapping (JAF_MAP_FIELDS) -----------------------------------------
// One batched call: map form-field LABELS (no user values) to the canonical
// vocabulary. Same consent gates as drafting: BYO key first, else the opt-in
// server AI, else {disabled}. The content side (field-mapper.js) caches results
// per host+label, so a page costs at most one call ever per device.
async function mapFields(labels) {
  const F = self.JAF && self.JAF.fieldMap;
  if (!F) return { error: "field-map core not loaded" };
  const list = (Array.isArray(labels) ? labels : []).slice(0, 20).map((l) => String(l == null ? "" : l).slice(0, 160));
  if (!list.length) return { mappings: {} };
  const settings = (await sGet("settings")) || {};
  const prompt = F.buildMapPrompt(list);

  // 1. BYO key → a dedicated JSON-only system prompt.
  if (settings.llmEnabled && settings.apiKey) {
    const system =
      "You map job-application form field labels to a fixed vocabulary of canonical keys. " +
      "Reply with ONLY the requested JSON object — no prose, no markdown.";
    const r = await callAnthropic(settings.apiKey, system, prompt, 300);
    if (r.error) return r;
    const mappings = F.parseMapResponse(r.answer, list.length);
    return mappings ? { mappings } : { error: "unparseable" };
  }

  // 2. Server AI rides the drafting endpoint as task "map" (13.1a), which gets an answer-in-the-
  //    requested-format prompt instead of the drafting one. The parse stays tolerant anyway —
  //    parseMapResponse digs the JSON out of prose, e.g. from a server older than 13.1a.
  if (settings.serverAiEnabled && settings.serverAiConsent && settings.apiBaseUrl && self.JAF && self.JAF.sync) {
    try {
      const provider = self.JAF.sync.providerFromSettings(settings, self.JAF.tracking.chromeTokenStore());
      if (await provider.isAuthenticated()) {
        const r = (await provider.aiDraft({ question: prompt, context: "", consent: true, task: "map" })) || {};
        if (r.answer) {
          const mappings = F.parseMapResponse(r.answer, list.length);
          return mappings ? { mappings } : { error: "unparseable" };
        }
        if (r.quotaExceeded) return { error: "quota" };
      }
    } catch (e) { return aiFailure(e); }
  }

  return { disabled: true };
}

chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  if (!msg || (msg.type !== "JAF_DRAFT" && msg.type !== "JAF_MAP_FIELDS" && msg.type !== "JAF_PICK")) return;
  if (msg.type === "JAF_PICK") {
    pickAnswer(msg.question, msg.options, msg.context)
      .then((r) => { track("answer_pick", { outcome: r.answer ? (r.cached ? "cached" : "picked") : draftOutcome(r) }); sendResponse(r); })
      .catch((e) => { track("answer_pick", { outcome: "error" }); sendResponse({ error: String(e) }); });
    return true; // async
  }
  if (msg.type === "JAF_MAP_FIELDS") {
    mapFields(msg.labels)
      .then((r) => { track("field_map", { outcome: r.mappings ? "mapped" : draftOutcome(r), n: msg.labels ? msg.labels.length : 0 }); sendResponse(r); })
      .catch((e) => { track("field_map", { outcome: "error" }); sendResponse({ error: String(e) }); });
    return true; // async
  }
  draftAnswer(msg.question, msg.context)
    .then((r) => { track("answer_draft", { outcome: draftOutcome(r) }); sendResponse(r); })
    .catch((e) => { track("answer_draft", { outcome: "error" }); sendResponse({ error: String(e) }); });
  return true; // async
});

// --- Web-app connect handoff (externally_connectable) -------------------------
// kiwiply.com's /connect page hands the extension a session after the user signs in on
// the web — single sign-in, no separate login in the extension. We only accept the
// handoff from our own web origins.
//
// The accept-list is DERIVED from the manifest's `externally_connectable.matches` rather
// than hardcoded. Chrome already enforces those matches; re-checking here is defence in
// depth, and deriving it keeps ONE source of truth — a dev-only origin (localhost:3000,
// added by wxt.config.ts in dev builds) can never outlive the manifest entry that allows it.
function connectOriginAllowed(origin, allowWildcards) {
  if (!origin) return false;
  const target = /^(https?):\/\/(.+)$/.exec(origin);
  if (!target) return false;
  let matches = [];
  try {
    const ec = chrome.runtime.getManifest().externally_connectable;
    matches = (ec && ec.matches) || [];
  } catch (_) {
    return false;
  }
  return matches.some((pattern) => {
    const m = /^(https?):\/\/(\*\.)?([^/*]+)\//.exec(pattern);
    if (!m || m[1] !== target[1]) return false;
    // A wildcard entry (the tenant hosts, *.kiwiply.com) exists for the prepare batch ONLY: it must
    // never let a tenant page hand over a session or fake a sync signal.
    if (m[2] && !allowWildcards) return false;
    const host = m[3];
    // `*.example.com` covers sub.example.com and example.com itself (Chrome's semantics).
    return m[2] ? target[2] === host || target[2].endsWith("." + host) : target[2] === host;
  });
}

// A MessageSender's origin: `sender.origin` on Chrome, derived from `sender.url` on Firefox,
// which doesn't populate `origin` for content scripts.
function senderOrigin(sender) {
  if (!sender) return "";
  if (sender.origin) return sender.origin;
  try { return new URL(sender.url).origin; } catch (_) { return ""; }
}

// ---- who is connected (separate enterprise accounts, docs/enterprise-v2/19 §6.1) -----------
// The extension holds ONE session, for a personal OR an enterprise account. Two accounts can
// share an email (one personal, one per organization), and an enterprise login is synthetic, so
// "the same account" is decided by the USER ID the web handed over — never by email or login.
const ACCOUNT_KINDS = ["PERSONAL", "ENTERPRISE"];
const ENT_LOGIN_RE = /^ent#/i;
function posInt(v) { const n = Number(v); return Number.isInteger(n) && n > 0 ? n : null; }
function cleanText(v, max) { return typeof v === "string" && v.trim() ? v.trim().slice(0, max) : ""; }

// The handoff's account fields -> the fields stored on the session. `ok:false` when an
// enterprise handoff cannot name its organization or its user (the connection is then refused
// rather than stored half-known). A handoff from an older web (no kind at all) is still accepted.
function accountFields(t) {
  const kind = ACCOUNT_KINDS.indexOf(t.kind) !== -1 ? t.kind : undefined;
  const userId = posInt(t.userId);
  const fields = {};
  if (kind) fields.kind = kind;
  if (userId) fields.userId = userId;
  // An email longer than the RFC limit is junk: dropped, never truncated into a different address.
  const email = cleanText(t.email, 1000);
  if (email && email.length <= 254) fields.email = email;
  if (kind === "ENTERPRISE") {
    const orgId = posInt(t.orgId);
    if (!orgId || !userId) return { ok: false };
    fields.orgId = orgId;
    fields.orgName = cleanText(t.orgName, 200) || "Organization";
    // The synthetic login (ent#<orgId>#...) is never kept: nothing may display or compare it.
  } else {
    const login = cleanText(t.username, 100);
    if (login && !ENT_LOGIN_RE.test(login)) fields.username = login;
  }
  return { ok: true, fields };
}

// The marker of whose learned answers these are (kept across a web sign-out): "uid:<userId>",
// or the bare username written by a build from before accounts carried a user id.
function ownerMarker(fields) {
  if (fields.userId) return "uid:" + fields.userId;
  return fields.username || "";
}
function parseOwner(marker) {
  const m = typeof marker === "string" ? marker : "";
  if (/^uid:\d+$/.test(m)) return { userId: Number(m.slice(4)) };
  return m ? { username: m } : {};
}
// Is `next` provably a different account from `prev`? Ids decide. A kind or organization change
// is also proof (an account is exactly one kind of one organization). Only for a previous
// session that predates user ids do the two usernames stand in; an unknown side proves nothing,
// and wiping on a guess would cost a Free user their device-only learned answers.
function accountSwitched(prev, next) {
  if (prev.userId && next.userId) return prev.userId !== next.userId;
  // A record with only a username predates accounts carrying a kind: that was always a personal login.
  const prevKind = prev.kind || (prev.username && !prev.userId ? "PERSONAL" : undefined);
  if (prevKind && next.kind && prevKind !== next.kind) return true;
  if (prev.kind === "ENTERPRISE" && next.kind === "ENTERPRISE" && prev.orgId && next.orgId && prev.orgId !== next.orgId) return true;
  if (!prev.userId && prev.username && next.username) return prev.username !== next.username;
  return false;
}

// Shared by both handoff paths below. Returns the response to send back.
async function acceptConnectSession(tokens) {
  const t = tokens || {};
  if (!t.access || !t.refresh) return { ok: false, reason: "missing-tokens" };
  const acct = accountFields(t);
  if (!acct.ok) return { ok: false, reason: "invalid-account" };
  try {
    // Ensure the API base is set, then store the session via the shared token store.
    const settings = (await sGet("settings")) || {};
    if (!settings.apiBaseUrl) { settings.apiBaseUrl = buildApiOrigin(); await sSet("settings", settings); }
    // A DIFFERENT account connecting over one that never signed out (the sign-out signal can be
    // missed — browser closed, extension updated) must not inherit its data: the previous
    // account's caches are cleared first, THEN the session is replaced (never two sessions).
    // After a web sign-out the session is gone, so the owner of any kept learned answers is read
    // from the marker that sign-out leaves behind.
    const store = self.JAF.tracking.chromeTokenStore();
    let prev = {};
    try { prev = (store.get ? await store.get() : {}) || {}; } catch (e) {}
    if (!prev.userId && !prev.username) prev = Object.assign({}, prev, parseOwner(await sGet(LEARNED_OWNER_KEY)));
    if (accountSwitched(prev, acct.fields)) await forgetAccount();
    await store.set(Object.assign({ access: t.access, refresh: t.refresh }, acct.fields));
    const owner = ownerMarker(acct.fields);
    if (owner) await sSet(LEARNED_OWNER_KEY, owner);
    track("extension_connected", {});
    return { ok: true };
  } catch (e) {
    return { ok: false, reason: String((e && e.message) || e) };
  }
}

// --- Web → extension change signal (Phase 11.1) --------------------------------
// The web app tells us the moment the profile/resumes changed or the user signed out,
// over the SAME origin-gated channel as the connect handoff (web/src/lib/extension-signal.ts).
// Before this, the mirror only refreshed when the drawer opened, throttled to 90 s, and a
// web sign-out never reached the extension at all.
//
//   { type: "KIWIPLY_SYNC", event: "changed" }   → pull the mirror now
//   { type: "KIWIPLY_SYNC", event: "signedOut" } → revoke (best-effort) + drop the session
const SYNC = "KIWIPLY_SYNC";

// Tell an open drawer to repaint from the fresh mirror. With no drawer there is no receiver,
// which Chrome reports through lastError rather than throwing — read it or the console fills
// with "Unchecked runtime.lastError" on every sync.
function broadcastMirrorUpdated() {
  try {
    chrome.runtime.sendMessage({ type: "KIWIPLY_MIRROR_UPDATED" }, () => { void chrome.runtime.lastError; });
  } catch (e) { /* no receiver, or messaging unavailable */ }
}

// Sign-out means this browser forgets the account: profile, resumes, learned answers, AI
// drafts and the plan badge (JAF.storage.clearAccountData owns the list). Best-effort — the
// token clear is the part that must not fail — and followed by a repaint so an open drawer
// doesn't keep showing what was just removed.
const LEARNED_OWNER_KEY = "learnedAnswersOwner"; // mirrors JAF.storage.OWNER_KEY

async function forgetAccount(opts) {
  const J = self.JAF || {};
  try {
    if (J.storage && J.storage.clearAccountData) await J.storage.clearAccountData(opts);
  } catch (e) { /* the session is already gone; the next connect starts from the server */ }
  broadcastMirrorUpdated();
}

async function handleSyncSignal(event) {
  const J = self.JAF || {};
  if (event === "signedOut") {
    // Mirrors options/actions.ts signOut(): revoke server-side if we can, then clear locally
    // regardless — the local clear is the part that must not fail.
    // First note whose learned answers these are: they survive a web sign-out, and once the
    // session is cleared below its username is gone.
    try {
      const who = ownerMarker((await J.tracking.chromeTokenStore().get()) || {});
      if (who) await sSet(LEARNED_OWNER_KEY, who);
    } catch (e) { /* the marker is also written on every connect */ }
    try {
      const settings = (await sGet("settings")) || {};
      const provider = J.sync.providerFromSettings(settings, J.tracking.chromeTokenStore());
      if (provider && provider.logout) await provider.logout();
    } catch (e) { /* best-effort revoke */ }
    try { await J.tracking.chromeTokenStore().clear(); } catch (e) { return { ok: false, reason: "clear-failed" }; }
    // Web sign-out keeps learned answers (user decision 2026-09-22) — see clearAccountData.
    await forgetAccount({ keepLearnedAnswers: true });
    track("extension_disconnected", { source: "web" });
    return { ok: true };
  }
  if (event === "changed") {
    try {
      const settings = (await sGet("settings")) || {};
      const provider = J.sync.providerFromSettings(settings, J.tracking.chromeTokenStore());
      if (!(await provider.isAuthenticated())) return { ok: false, reason: "not-connected" };
      // Pull unconditionally: the web just told us it changed something, so asking for the
      // version first would be a round-trip to learn what we already know.
      await J.sync.pullAll(provider, J.storage);
      // But DO record the version we just pulled under, or the next scheduled check (11.3)
      // would see a stale marker and pull the very same data again.
      let version = null;
      let plan = null;
      try {
        const answer = await provider.profileVersion();
        if (typeof answer === "string") version = answer;
        else if (answer) { version = answer.version || null; plan = answer.plan || null; }
      } catch (e) { /* older server / offline */ }
      const s2 = (await sGet("settings")) || {};
      s2.__profileVersion = version || null;
      s2.__lastPull = Date.now();
      if (plan) s2.plan = plan;              // 12.3 — display-only; gating stays server-side
      await sSet("settings", s2);
      broadcastMirrorUpdated();
      return { ok: true };
    } catch (e) {
      return { ok: false, reason: String((e && e.message) || e) };
    }
  }
  return { ok: false, reason: "unknown-event" };
}

// Everything the web app may send us, once the origin gate has passed. Returns a promise
// for a response, or null when the message isn't one of ours (so the listener stays quiet).
function routeWebMessage(msg) {
  if (!msg) return null;
  if (msg.type === "KIWIPLY_CONNECT") return acceptConnectSession(msg.tokens);
  if (msg.type === SYNC) return handleSyncSignal(msg.event);
  return null;
}

// Path 1 — Chrome: the web page messages the extension directly (externally_connectable).
chrome.runtime.onMessageExternal.addListener((msg, sender, sendResponse) => {
  // "Prepare selected openings" comes from a tenant host too (*.kiwiply.com); it has its own gate.
  if (msg && msg.type === PREPARE_MSG) { handlePrepare(msg, senderOrigin(sender), sender && sender.tab && sender.tab.id).then(sendResponse); return true; }
  if (!connectOriginAllowed(senderOrigin(sender))) return;
  const p = routeWebMessage(msg);
  if (!p) return;
  p.then(sendResponse);
  return true; // async
});

// Path 2 — Firefox: there is no externally_connectable (https://bugzil.la/1319168), so the page
// posts to itself and the connect-relay content script forwards it here as an ordinary internal
// message. The sender is then one of OUR content scripts, and the origin gate is the same one —
// a content script on an ATS page cannot hand over a session or fake a sync signal, only one
// running on an origin the accept-list allows.
chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  if (!msg || (msg.type !== "KIWIPLY_CONNECT" && msg.type !== SYNC && msg.type !== PREPARE_MSG)) return;
  if (!sender || !sender.tab) return;           // must come from a page, not another extension page
  if (msg.type === PREPARE_MSG) { handlePrepare(msg, senderOrigin(sender), sender && sender.tab && sender.tab.id).then(sendResponse); return true; }
  if (!connectOriginAllowed(senderOrigin(sender))) return;
  const p = routeWebMessage(msg);
  if (!p) return;
  p.then(sendResponse);
  return true; // async
});

// --- Prepare selected openings (roadmap X12.9 / E7.x; contract: ARCHITECTURE.md "Prepare batch") --------
// A consultant ticks openings on the web and presses "Prepare selected". The web sends ONE message here;
// we ACK within 3 s, then open one tab per job (paced, at most 5 at once), run the normal review-overlay
// fill in each with the consultant's own mirrored profile, flag what is still empty, and WAIT. Nothing is
// ever submitted, no sign-in or CAPTCHA is worked around, and no attestation box is ticked. The logic is
// JAF.prepareBatch (src/lib/prepare-batch.js, unit-tested); this is only the chrome.* wiring.
const PREPARE_MSG = "KIWIPLY_PREPARE_BATCH";
const BATCH_INDEX_KEY = "prepareBatchIndex";
const CONTENT_FILES = ["content-scripts/content.js"];

function prepareOriginAllowed(origin) {
  if (!origin) return false;
  const PB = self.JAF.prepareBatch;
  return connectOriginAllowed(origin, true) || PB.tenantOriginAllowed(origin);
}

async function batchSession() { return (await sGet("trackingAuth")) || {}; }

const batchIndex = {
  async get() {
    try {
      if (chrome.storage.session) {
        const o = await chrome.storage.session.get(BATCH_INDEX_KEY);
        return (o && o[BATCH_INDEX_KEY]) || null;
      }
    } catch (e) { /* fall through to local */ }
    return (await sGet(BATCH_INDEX_KEY)) || null;
  },
  async set(v) {
    try {
      if (chrome.storage.session) {
        if (v) await chrome.storage.session.set({ [BATCH_INDEX_KEY]: v }); else await chrome.storage.session.remove(BATCH_INDEX_KEY);
        return;
      }
    } catch (e) { /* fall through to local */ }
    if (v) await sSet(BATCH_INDEX_KEY, v); else await new Promise((res) => chrome.storage.local.remove(BATCH_INDEX_KEY, () => res(true)));
  },
};

function batchSendTo(tabId, msg, frameId) {
  return new Promise((resolve, reject) => {
    const opts = frameId === undefined ? {} : { frameId };
    chrome.tabs.sendMessage(tabId, msg, opts, (resp) => {
      if (chrome.runtime.lastError) reject(new Error(chrome.runtime.lastError.message)); else resolve(resp);
    });
  });
}

async function batchInject(tabId) {
  try { const r = await batchSendTo(tabId, { type: "JAF_PING" }, 0); if (r && r.ok) return; } catch (e) { /* not injected yet */ }
  // Throws on a site the manifest has no host permission for: the caller reports "unsupported".
  await chrome.scripting.executeScript({ target: { tabId, allFrames: true }, files: CONTENT_FILES });
}

async function batchScanFrames(tabId) {
  let frames = [];
  try { frames = (await chrome.webNavigation.getAllFrames({ tabId })) || []; } catch (e) { /* top frame only */ }
  if (!frames.length) frames = [{ frameId: 0 }];
  const out = [];
  for (const f of frames) {
    try {
      const r = await batchSendTo(tabId, { type: "JAF_PING" }, f.frameId);
      if (r && r.ok) out.push({ frameId: f.frameId, adapter: r.adapter, fieldCount: r.fieldCount });
    } catch (e) { /* frame not injectable */ }
  }
  return out;
}

async function blobToBase64(blob) {
  const bytes = new Uint8Array(await blob.arrayBuffer());
  let bin = "";
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  return btoa(bin);
}

let batchMirrorCheckedAt = 0;
// The consultant's OWN mirrored profile + the resume they last used (else their default, else the first).
async function loadBatchMirror(job) {
  const J = self.JAF;
  if (Date.now() - batchMirrorCheckedAt > 60 * 1000) {
    batchMirrorCheckedAt = Date.now();
    await runVersionCheck("batch"); // never throws; a stale mirror is still usable
  }
  const [bio, resumes, settings] = await Promise.all([J.storage.getBio(), J.storage.getResumes(), J.storage.getSettings()]);
  // A job that names its resume (the one the consultant's marketer tailored for it, approved by this Prepare) gets exactly that resume, never another.
  if (job && job.resumeId) {
    const pinned = await loadPinnedResume(J, resumes, job.resumeId);
    if (pinned) return { bio, ...pinned };
    const requested = (resumes || []).find((r) => r && r.serverId != null && String(r.serverId) === String(job.resumeId));
    return {
      bio,
      resume: null,
      file: null,
      resumeRef: null,
      resumeBlocked: { resumeId: Number(job.resumeId), label: requested && requested.label ? requested.label : "" },
    };
  }
  let resume = J.sync.chooseResume(resumes, settings.lastResumeId);
  // A resume created on the web has its PDF on the server only: fetch it once so the form gets it too.
  if (resume && !resume.hasFile) {
    try {
      const provider = await trackingProvider();
      if (provider) resume = await J.sync.ensureResumeFile(provider, J.storage, resume);
    } catch (e) { /* the fill goes on without the file */ }
    // Still nothing to attach (offline, or a record-only resume): a live resume that does have a file is better than none.
    if (!resume.hasFile) {
      const withFile = (resumes || []).find((r) => r && !r.archived && r.hasFile);
      if (withFile) resume = withFile;
    }
  }
  let file = null;
  if (resume && resume.hasFile) {
    try {
      const blob = await J.storage.getResumeFile(resume.id);
      if (blob) file = { rawName: resume.fileName || "", type: blob.type || "application/pdf", base64: await blobToBase64(blob) };
    } catch (e) { /* attach is optional */ }
  }
  return {
    bio, resume, file,
    resumeRef: resume ? { serverId: resume.serverId != null ? resume.serverId : null, label: resume.label } : null,
  };
}

// The consultant's resume with this server id, with its PDF: from the mirror (fetching the file once), else straight from the server (their own
// resume only: GET /api/resumes/{id}/file is owner-only). Null when it cannot be had: the caller then falls back to the usual pick.
async function loadPinnedResume(J, resumes, resumeId) {
  let resume = (resumes || []).find((r) => r && r.serverId != null && String(r.serverId) === String(resumeId)) || null;
  if (resume && resume.archived) return null;
  let provider = null;
  try { provider = await trackingProvider(); } catch (e) { provider = null; }
  if (resume && !resume.hasFile && provider) {
    try { resume = await J.sync.ensureResumeFile(provider, J.storage, resume); } catch (e) { /* tried */ }
  }
  if (resume && resume.hasFile) {
    try {
      const blob = await J.storage.getResumeFile(resume.id);
      if (blob) {
        const file = { rawName: resume.fileName || "", type: blob.type || "application/pdf", base64: await blobToBase64(blob) };
        return { resume, file, resumeRef: { serverId: resume.serverId, label: resume.label } };
      }
    } catch (e) { /* try the server */ }
  }
  if (!provider || typeof provider.downloadResumeFile !== "function") return null;
  try {
    const got = await provider.downloadResumeFile(resumeId);
    if (!got || !got.blob || !got.blob.size) return null;
    const file = { rawName: got.fileName || "", type: got.type || got.blob.type || "application/pdf", base64: await blobToBase64(got.blob) };
    return { resume: resume || null, file, resumeRef: { serverId: Number(resumeId), label: (resume && resume.label) || got.fileName || "" } };
  } catch (e) { return null; }
}

let _batch = null;
function batchController() {
  if (_batch) return _batch;
  const PB = self.JAF.prepareBatch;
  const activate = (id) => chrome.tabs.update(id, { active: true });
  const preparer = PB.createPreparer({
    inject: batchInject, scanFrames: batchScanFrames, sendTo: batchSendTo, loadMirror: loadBatchMirror, activate,
  });
  const controller = PB.createController({
    tabs: {
      create: (o) => chrome.tabs.create(o),
      get: (id) => chrome.tabs.get(id),
      activate,
      review: (id) => batchSendTo(id, { type: "JAF_BATCH_REVIEW" }, 0),
    },
    storage: {
      get: (k) => sGet(k),
      set: (k, v) => sSet(k, v),
      remove: (k) => new Promise((res) => chrome.storage.local.remove(k, () => res(true))),
    },
    index: batchIndex,
    readSession: batchSession,
    getProvider: trackingProvider,
    prepareTab: (tabId, job, batch) => preparer.prepare(tabId, job, batch),
  });
  const receiver = PB.createReceiver({
    originAllowed: prepareOriginAllowed,
    readSession: batchSession,
    readSettings: () => self.JAF.storage.getSettings(),
    saveSettings: (s) => self.JAF.storage.saveSettings(s),
    getProvider: trackingProvider,
    controller,
  });
  _batch = { controller, receiver, preparer };
  return _batch;
}

// -> the ACK for the page (always an object for our message type). `originTabId`: the web page's tab.
async function handlePrepare(msg, origin, originTabId) {
  try {
    const ackMsg = await batchController().receiver.receive(msg, origin, { originTabId });
    track("prepare_batch", { accepted: !!(ackMsg && ackMsg.accepted), reason: ackMsg && ackMsg.reason ? ackMsg.reason : "" });
    return ackMsg || { type: self.JAF.prepareBatch.MSG_ACK, accepted: false, reason: "ignored" };
  } catch (e) {
    return { type: self.JAF.prepareBatch.MSG_ACK, sessionId: msg && typeof msg.sessionId === "string" ? msg.sessionId : undefined, accepted: false, reason: "error" };
  }
}

// Messages about the batch from OUR OWN code: the content script of a batch tab (progress counts) and the
// drawer (status / open next / stop / dismiss). A web page can reach neither: it has no runtime id, and the
// drawer check also requires the sender to be an extension page.
function fromOurExtensionPage(sender) {
  try { return !!sender && sender.id === chrome.runtime.id && String(sender.url || "").indexOf(chrome.runtime.getURL("")) === 0; } catch (e) { return false; }
}
chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  if (!msg || typeof msg.type !== "string" || msg.type.indexOf("JAF_BATCH_") !== 0) return;
  let ctl;
  try { ctl = batchController().controller; } catch (e) { return; }
  if (msg.type === "JAF_BATCH_PROGRESS") {
    if (!sender || !sender.tab || sender.id !== chrome.runtime.id) return;
    const tabId = sender.tab.id;
    ctl.onProgress(tabId, msg)
      .then(() => { if (msg.phase === "filled") batchController().preparer.fillDone(tabId); sendResponse({ ok: true }); })
      .catch(() => sendResponse({ ok: false }));
    return true;
  }
  if (!fromOurExtensionPage(sender)) return;
  const act = {
    JAF_BATCH_STATUS: () => ctl.status(),
    JAF_BATCH_OPEN_NEXT: () => ctl.openNext(),
    JAF_BATCH_FOCUS_JOB: () => ctl.focusJob(msg.matchId),
    JAF_BATCH_STOP: () => ctl.stop(),
    JAF_BATCH_DISMISS: () => ctl.dismiss(),
  }[msg.type];
  if (!act) return;
  act().then(sendResponse).catch(() => sendResponse(null));
  return true;
});

// Tab lifecycle. Every handler reads the persisted state, so a worker restart loses nothing; a tab event
// for a tab that is not in the batch costs one cheap session-storage read.
if (chrome.tabs.onUpdated) {
  chrome.tabs.onUpdated.addListener((tabId, changeInfo) => {
    if (!changeInfo || changeInfo.status !== "complete") return;
    try { batchController().controller.onTabUpdated(tabId, changeInfo).catch(() => {}); } catch (e) { /* batch module unavailable */ }
  });
}


// --- Scheduled + focus-driven version checks (Phase 11.3) ----------------------
// The 11.1 signal only fires while a kiwiply.com tab is open. These two cover everything
// else: a change made on another device, or on the web with the extension's browser closed.
// Both run the same cheap check — GET the profile version (11.2) and pull only if it moved.
const SYNC_ALARM = "kiwiply-sync";
const SYNC_ALARM_MINUTES = 15;
// A guard, NOT the old throttle: it bounds how often we spend a round-trip asking, while the
// pull itself is already gated on the answer. Refocusing the browser repeatedly is common.
const FOCUS_CHECK_MS = 60 * 1000;
let lastFocusCheck = 0;

function ensureSyncAlarm() {
  try { chrome.alarms.create(SYNC_ALARM, { periodInMinutes: SYNC_ALARM_MINUTES }); } catch (e) {}
}

// Ask the server whether anything changed; pull and tell the drawer only if it did.
// Every exit is a reason rather than a throw — this runs unattended on a timer.
async function runVersionCheck(source) {
  const J = self.JAF || {};
  try {
    const settings = (await sGet("settings")) || {};
    if (!settings.apiBaseUrl) return { ok: false, reason: "not-configured" };
    const provider = J.sync.providerFromSettings(settings, J.tracking.chromeTokenStore());
    if (!(await provider.isAuthenticated())) return { ok: false, reason: "not-connected" };
    const r = (await J.sync.checkAndPull(provider, J.storage, settings)) || {};
    if (r.pulled) {
      broadcastMirrorUpdated();
      track("mirror_pulled", { source });
    }
    return { ok: true, pulled: !!r.pulled, reason: r.reason, source };
  } catch (e) {
    return { ok: false, reason: String((e && e.message) || e) };
  }
}

// MV3 tears the worker down when idle, so the alarm is what wakes it; re-create it on both
// install/update and browser start, since alarms don't survive an extension update.
chrome.runtime.onInstalled.addListener(ensureSyncAlarm);
if (chrome.runtime.onStartup) {
  chrome.runtime.onStartup.addListener(() => {
    ensureSyncAlarm();
    // A browser restart closed the batch's tabs: forget them, deliver unsent events, keep opening the queue.
    try { batchController().controller.reconcile().catch(() => {}); } catch (e) { /* batch module unavailable */ }
  });
}
if (chrome.alarms && chrome.alarms.onAlarm) {
  chrome.alarms.onAlarm.addListener((alarm) => {
    if (alarm && alarm.name === SYNC_ALARM) {
      runVersionCheck("alarm");
      try { batchController().controller.flush(); } catch (e) { /* unsent batch events retry on the next one */ }
    }
  });
}

// Coming back to the browser is the moment a stale mirror is about to be used. Guarded so
// alt-tabbing doesn't spray requests. (chrome.windows is absent in some contexts.)
if (chrome.windows && chrome.windows.onFocusChanged) {
  chrome.windows.onFocusChanged.addListener((windowId) => {
    if (windowId === chrome.windows.WINDOW_ID_NONE) return; // focus left the browser entirely
    const now = Date.now();
    if (now - lastFocusCheck < FOCUS_CHECK_MS) return;
    lastFocusCheck = now;
    runVersionCheck("focus");
  });
}

// --- AI job-detail enrichment (Phase 3.6) --------------------------------------
// Opt-in via its OWN toggle (settings.jobAiEnabled, default OFF). Fills only the gaps
// the deterministic capture chain left (jobType / jobMode / structured salary) from
// the posting's PUBLIC description text — never profile or resume data — and never
// overrides a field the page stated. Same two-tier model chain as drafting: BYO key
// first, else the opt-in server AI. Cached per posting so a job costs at most one
// call ever; best-effort throughout (a failure just returns the capture unchanged).
const ENRICH_KEY = "enrichCache";
const ENRICH_MAX = 40;

async function enrichCapture(capture) {
  const E = self.JAF && self.JAF.jobEnrich;
  if (!E || !capture) return capture;
  try {
    const settings = (await sGet("settings")) || {};
    if (!settings.jobAiEnabled) return capture;
    if (!E.needsEnrichment(capture)) return capture;
    const key = E.cacheKey(capture);
    const cache = (await sGet(ENRICH_KEY)) || {};
    if (cache[key]) {
      track("job_enrich", { outcome: "cached" });
      return E.applyEnrichment(capture, cache[key].parsed);
    }

    const prompt = E.buildEnrichPrompt(capture);
    let raw = null;
    if (settings.llmEnabled && settings.apiKey) {
      const system =
        "You extract structured facts from job postings. Reply with ONLY the requested JSON object — " +
        "no prose, no markdown. Use null for anything the text does not explicitly state; never infer or guess.";
      const r = await callAnthropic(settings.apiKey, system, prompt, 200);
      if (r.error || !r.answer) { track("job_enrich", { outcome: "error" }); return capture; }
      raw = r.answer;
    } else if (settings.serverAiEnabled && settings.serverAiConsent && settings.apiBaseUrl && self.JAF.sync) {
      const provider = self.JAF.sync.providerFromSettings(settings, self.JAF.tracking.chromeTokenStore());
      if (!(await provider.isAuthenticated())) return capture;
      const r = (await provider.aiDraft({ question: prompt, context: "", consent: true, task: "enrich" })) || {};
      if (!r.answer) { track("job_enrich", { outcome: r.quotaExceeded ? "quota" : "disabled" }); return capture; }
      raw = r.answer;
    } else {
      return capture; // toggle is on but no AI backend is available
    }

    const parsed = E.parseEnrichResponse(raw);
    if (!parsed) { track("job_enrich", { outcome: "unparseable" }); return capture; }
    cache[key] = { parsed, ts: Date.now() };
    const keys = Object.keys(cache);
    if (keys.length > ENRICH_MAX) {
      keys.sort((a, b) => (cache[a].ts || 0) - (cache[b].ts || 0))
        .slice(0, keys.length - ENRICH_MAX)
        .forEach((k) => delete cache[k]);
    }
    await sSet(ENRICH_KEY, cache);
    track("job_enrich", { outcome: "enriched" });
    return E.applyEnrichment(capture, parsed);
  } catch (e) {
    return capture; // enrichment must never block tracking
  }
}

// --- Application tracking (Phase 3.2) -----------------------------------------
// On fill: upsert a DRAFT (dedup server-side on externalJobId/jobUrl). On a detected
// submission: flip that DRAFT to APPLIED. Both are best-effort and silent — if the
// user isn't signed in or hasn't configured a backend, tracking simply no-ops.
const PENDING_KEY = "trackingPending";       // { [tabId]: {serverId, externalJobId, jobUrl, ts} }
const CONFIRM_WINDOW_MS = 30 * 60 * 1000;    // only confirm a fill within 30 min of logging it

async function trackingProvider() {
  const settings = (await sGet("settings")) || {};
  if (!settings.apiBaseUrl) return null;
  const provider = self.JAF.sync.providerFromSettings(settings, self.JAF.tracking.chromeTokenStore());
  try { if (!(await provider.isAuthenticated())) return null; } catch (e) { return null; }
  return provider;
}

async function pendGet() { return (await sGet(PENDING_KEY)) || {}; }

// --- Fill telemetry (Phase 10.1) -----------------------------------------------
// Counts per fill, so adapter work (10.4) is directed by data. The content script has already
// reduced the page to an ATS family; this adds the extension version and forwards. The same
// opt-out as the rest of the extension's analytics applies, and nothing is sent when signed out.
async function telemetryAllowed() {
  const s = (await sGet("settings")) || {};
  return !s.analyticsOptOut;
}

async function recordFillStats(stats) {
  if (!stats || !stats.id) return { ok: false, reason: "no-stats" };
  if (!(await telemetryAllowed())) return { ok: false, reason: "opted-out" };
  const provider = await trackingProvider();
  if (!provider || !provider.recordFill) return { ok: false, reason: "not-connected" };
  let version = null;
  try { version = (chrome.runtime.getManifest() || {}).version || null; } catch (e) {}
  const event = {
    id: String(stats.id),
    ats: stats.ats,
    adapter: stats.adapter,
    fieldsFound: stats.fieldsFound,
    fieldsFilled: stats.fieldsFilled,
    fieldsFailed: stats.fieldsFailed,
    requiredLeftEmpty: stats.requiredLeftEmpty,
    attachmentsFailed: stats.attachmentsFailed,
    extVersion: version,
  };
  try { await provider.recordFill(event); return { ok: true }; }
  catch (e) { return { ok: false, reason: String((e && e.message) || e) }; }
}

async function recordFillCorrection(id) {
  if (!id || !(await telemetryAllowed())) return { ok: false, reason: "skipped" };
  const provider = await trackingProvider();
  if (!provider || !provider.recordFillCorrection) return { ok: false, reason: "not-connected" };
  try { await provider.recordFillCorrection(String(id)); return { ok: true }; }
  catch (e) { return { ok: false, reason: String((e && e.message) || e) }; }
}

// --- Learned answers → suggested profile values (Phase 10.3d) ---------------------
// The content script reports what the user answered to PROFILE questions after a fill. The server
// keeps them as suggestions the user reviews on the web; nothing here touches the profile. The
// page address never leaves the device: it is reduced to a salted hash that can only say "same
// application or a different one" (the server's rule for offering a change needs 2 different
// ones). The salt is random per install, so the hash can't be looked up against known job URLs.
const LEARN_SALT_KEY = "learnSalt";
const LEARN_MAX_BATCH = 25;

async function learnAllowed() {
  const s = (await sGet("settings")) || {};
  return s.learnFromApplications !== false; // on by default (user decision 2026-09-22)
}

async function applicationContext(page) {
  let salt = await sGet(LEARN_SALT_KEY);
  if (!salt) {
    const bytes = new Uint8Array(16);
    crypto.getRandomValues(bytes);
    salt = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    await sSet(LEARN_SALT_KEY, salt);
  }
  const data = new TextEncoder().encode(salt + "|" + String(page || "").toLowerCase());
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", data));
  // base64url, 22 chars (~128 bits) — fits the server's [A-Za-z0-9_-]{1,64}.
  let bin = "";
  digest.slice(0, 16).forEach((b) => { bin += String.fromCharCode(b); });
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

async function recordLearnedAnswers(answers, page) {
  if (!Array.isArray(answers) || !answers.length) return { ok: false, reason: "empty" };
  if (!(await learnAllowed())) return { ok: false, reason: "off" };
  const provider = await trackingProvider();
  if (!provider || !provider.recordLearnedAnswers) return { ok: false, reason: "not-connected" };
  const context = await applicationContext(page);
  const body = answers
    .filter((a) => a && typeof a.fieldKey === "string" && typeof a.value === "string" && a.value.trim())
    .slice(0, LEARN_MAX_BATCH)
    .map((a) => ({ fieldKey: a.fieldKey, value: a.value.slice(0, 500), context }));
  if (!body.length) return { ok: false, reason: "empty" };
  try { await provider.recordLearnedAnswers(body); return { ok: true, sent: body.length }; }
  catch (e) { return { ok: false, reason: String((e && e.message) || e) }; }
}

// 13.1b: Pro AI is a budget, reported as a percentage with a reset date — never dollars. Since 15.5
// it's per billing period, so the reset is the renewal date, not the 1st. "used/quota" is still what a Free user's resume-parse count looks like, and what a server
// older than 13.1b sends.
function aiLimitMessage(r) {
  const when = r && r.resetsAt ? new Date(r.resetsAt) : null;
  if (when && !isNaN(when.getTime())) {
    const day = when.toLocaleDateString(undefined, { month: "long", day: "numeric", timeZone: "UTC" });
    return `You've used your Kiwiply AI for now — it resets on ${day}.`;
  }
  return `Monthly AI limit reached (${r.used}/${r.quota}).`;
}

async function logFill(capture, resume, tabId, opportunity) {
  const provider = await trackingProvider();
  if (!provider) return; // not configured / not signed in
  capture = await enrichCapture(capture); // opt-in gap-fill; no-op unless enabled
  let saved;
  try { saved = await self.JAF.appTracking.pushDraft(provider, capture, resume); } catch (e) { return; }
  if (saved && saved.serverId != null && tabId != null) {
    const pend = await pendGet();
    pend[tabId] = { serverId: saved.serverId, externalJobId: saved.externalJobId || null, jobUrl: saved.jobUrl || null, ts: Date.now() };
    // WP5c: the consultant filled an ASSIGNED job from the drawer — remember which one, so the
    // confirmed submit can report it. Only {orgId,id}; sanitised, never the page's own data.
    const ref = self.JAF.appTracking.opportunityRef(opportunity);
    if (ref) pend[tabId].opportunity = ref;
    await sSet(PENDING_KEY, pend);
  }
}

async function saveJob(capture) {
  const provider = await trackingProvider();
  if (!provider) return { ok: false, reason: "not-signed-in" };
  capture = await enrichCapture(capture); // opt-in gap-fill; no-op unless enabled
  try {
    const saved = await self.JAF.appTracking.pushSaved(provider, capture);
    return { ok: true, serverId: saved && saved.serverId, status: saved && saved.status };
  } catch (e) {
    return { ok: false, reason: String((e && e.message) || e) };
  }
}

async function confirmForTab(tabId) {
  if (tabId == null) return;
  const pend = await pendGet();
  const p = pend[tabId];
  if (!p) return;
  if (Date.now() - (p.ts || 0) > CONFIRM_WINDOW_MS) { delete pend[tabId]; await sSet(PENDING_KEY, pend); return; }
  const provider = await trackingProvider();
  if (!provider) return;
  try { await self.JAF.appTracking.confirmSubmission(provider, p.serverId, new Date().toISOString()); } catch (e) { return; }
  track("application_submitted", {});
  delete pend[tabId];
  await sSet(PENDING_KEY, pend);
  // WP5c: best-effort — never affects the user's own flow, which has already succeeded above.
  try { await self.JAF.appTracking.linkOpportunityAfterSubmit(provider, p); } catch (e) { /* the server linker is the fallback */ }
}

chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  if (!msg || !msg.type) return;
  const tabId = sender && sender.tab ? sender.tab.id : null;
  if (msg.type === "JAF_LOG_FILL") {
    track("autofill", { ats: (msg.capture && msg.capture.atsPlatform) || "unknown" });
    logFill(msg.capture, msg.resume, tabId, msg.opportunity).then(() => sendResponse({ ok: true })).catch(() => sendResponse({ ok: false }));
    return true; // async
  }
  if (msg.type === "JAF_SUBMIT_DETECTED") {
    // A prepare-batch tab: report it to the batch (independent of the draft/APPLIED tracking below).
    if (tabId != null) { try { batchController().controller.onSubmitDetected(tabId).catch(() => {}); } catch (e) {} }
    confirmForTab(tabId).then(() => sendResponse({ ok: true })).catch(() => sendResponse({ ok: false }));
    return true; // async
  }
  // Phase 10.1 — fill telemetry, from our own content scripts only.
  if (msg.type === "JAF_FILL_STATS" || msg.type === "JAF_FILL_CORRECTED") {
    if (!sender || !sender.tab) return;
    const p = msg.type === "JAF_FILL_STATS" ? recordFillStats(msg.stats) : recordFillCorrection(msg.id);
    p.then(sendResponse).catch(() => sendResponse({ ok: false }));
    return true; // async
  }
  // Phase 10.3d — learned answers, from our own content scripts only.
  if (msg.type === "JAF_LEARNED_ANSWERS") {
    if (!sender || !sender.tab) return;
    recordLearnedAnswers(msg.answers, msg.page).then(sendResponse).catch(() => sendResponse({ ok: false }));
    return true; // async
  }
  if (msg.type === "JAF_SAVE_JOB") {
    track("save_job", { ats: (msg.capture && msg.capture.atsPlatform) || "unknown" });
    saveJob(msg.capture).then(sendResponse).catch((e) => sendResponse({ ok: false, reason: String(e) }));
    return true; // async
  }
});

// Redirect to a "thank you" / confirmation page on a tracked tab = a submission.
chrome.webNavigation.onCompleted.addListener(async (d) => {
  if (d.frameId !== 0) return; // top frame only
  // A prepare-batch tab that lands on a confirmation page counts as submitted, tracked draft or not.
  if (self.JAF.appTracking.isSuccessUrl(d.url)) {
    try { batchController().controller.onSuccessNavigation(d.tabId, d.url).catch(() => {}); } catch (e) {}
  }
  const pend = await pendGet();
  const p = pend[d.tabId];
  if (!p) return;
  // Ignore navigations that land back on the same job page (not a confirmation).
  if (p.jobUrl && d.url && d.url.split("#")[0] === p.jobUrl.split("#")[0]) return;
  if (!self.JAF.appTracking.isSuccessUrl(d.url)) return;
  await confirmForTab(d.tabId);
});

// Forget a tab's pending entry when it closes.
chrome.tabs.onRemoved.addListener(async (tabId) => {
  try { batchController().controller.onTabRemoved(tabId).catch(() => {}); } catch (e) {}
  const pend = await pendGet();
  if (pend[tabId]) { delete pend[tabId]; await sSet(PENDING_KEY, pend); }
});
