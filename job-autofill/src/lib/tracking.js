/* tracking.js — the ONE network seam to a sync backend. window.JAF.tracking
 *
 * The extension must not be hardwired to the Dossier API. Every call to a tracking
 * backend goes through a `TrackingProvider` whose methods speak canonical shapes
 * (the same bio/resume vocabulary the rest of the extension uses), never a wire
 * format. `createKiwiplyProvider()` implements it for our Spring Boot API; a future
 * provider can target a different backend by implementing the same contract.
 *
 *   RULE: no `fetch()` to the tracking backend lives anywhere but this file.
 *   Endpoint + auth are CONFIG (baseUrl + a token store), not constants.
 *
 * Pure data layer — no DOM. Attaches to globalThis.JAF so it loads in the popup,
 * options page, and the service worker alike.
 */
(function () {
  const JAF = (globalThis.JAF = globalThis.JAF || {});

  // ---- errors ------------------------------------------------------------
  class ApiError extends Error {
    constructor(status, message, body) {
      super(message || "API error " + status);
      this.name = "ApiError";
      this.status = status;
      this.body = body;
      // The server's machine-readable reason, lifted out of the ProblemDetail so callers can
      // branch without digging through the body: PRO_REQUIRED / RESUME_LIMIT (402),
      // BILLING_DISABLED (503), ALREADY_SUBSCRIBED (409). Null when the error carries none.
      this.code = (body && typeof body === "object" && typeof body.code === "string") ? body.code : null;
      // K7.6: on a 402 the server names the plan that unlocks the feature: { planKey, planName, interval, amountMinor, currency, path }.
      // Only a same-site path is kept, so the panel can send the person straight to that plan.
      const up = body && typeof body === "object" ? body.upgrade : null;
      this.upgrade = up && typeof up === "object" && typeof up.path === "string" && up.path.charAt(0) === "/" ? up : null;
    }
  }
  class NotSupportedError extends Error {
    constructor(message) {
      super(message || "Not supported by this provider yet");
      this.name = "NotSupportedError";
    }
  }

  // ---- the contract ------------------------------------------------------
  // A documented base: every method rejects until a concrete provider overrides
  // it. Endpoints that don't exist server-side yet stay as NotSupportedError so a
  // caller fails loudly rather than silently no-op'ing.
  class TrackingProvider {
    configure(/* { baseUrl } */) { throw new NotSupportedError("configure"); }
    isAuthenticated() { return false; }
    async register(/* { login, email, password } */) { throw new NotSupportedError("register"); }
    async login(/* { username, password } */) { throw new NotSupportedError("login"); }
    async refresh() { throw new NotSupportedError("refresh"); }
    async logout() { throw new NotSupportedError("logout"); }
    async pullProfile() { throw new NotSupportedError("pullProfile"); }
    async pushProfile(/* bio */) { throw new NotSupportedError("pushProfile"); }
    async listResumes() { throw new NotSupportedError("listResumes"); }
    // Phase 11.2 — the server's fingerprint of bio + resumes; the extension re-pulls only when it
    // changes. Since 12.3 it also carries the plan: { version, plan }.
    async profileVersion() { throw new NotSupportedError("profileVersion"); }
    // Phase 13.1c — this month's AI meter. Implemented by createKiwiplyProvider.
    async aiUsage() { throw new NotSupportedError("aiUsage"); }
    // Phase 13.2 — score the user's resumes against a job description (Pro).
    async resumeMatch(/* { jobDescription, role, company, consent } */) { throw new NotSupportedError("resumeMatch"); }
    // Phase 13.3 — one resume against one job: match %, missing keywords, red flags (Pro).
    async jobFit(/* { resumeId, jobDescription, role, company, consent } */) { throw new NotSupportedError("jobFit"); }
    async pushResume(/* resume */) { throw new NotSupportedError("pushResume"); }
    async deleteResume(/* serverId */) { throw new NotSupportedError("deleteResume"); }
    async archiveResume(/* serverId, archived */) { throw new NotSupportedError("archiveResume"); }
    async createResume(/* meta */) { throw new NotSupportedError("createResume (Phase 3b)"); }
    async uploadResumeFile(/* serverId, fileBlob, fileName */) { throw new NotSupportedError("uploadResumeFile (Phase 3b)"); }
    async importUploadedResume(/* serverId */) { throw new NotSupportedError("importUploadedResume (Resume Builder)"); }
    // The stored file of one of the user's resumes (pull-only: the mirror caches it so a fill can attach it).
    async downloadResumeFile(/* serverId */) { throw new NotSupportedError("downloadResumeFile"); }
    async uploadApplicationAttachment(/* serverId, fileBlob, fileName */) { throw new NotSupportedError("uploadApplicationAttachment (Phase 3d)"); }
    // Phase 3 (application tracking) — implemented by createKiwiplyProvider.
    async pushApplication(/* app */) { throw new NotSupportedError("pushApplication"); }
    async listApplications() { throw new NotSupportedError("listApplications"); }
    async updateApplication(/* serverId, changes */) { throw new NotSupportedError("updateApplication"); }
    async deleteApplication(/* serverId */) { throw new NotSupportedError("deleteApplication"); }
    // Phase 4 (field-cache sync) — declared so the seam is complete; implemented later.
    async syncFieldCache(/* entries */) { throw new NotSupportedError("syncFieldCache (Phase 4)"); }
    // Phase 5 — server-side metered AI drafting (opt-in). Implemented by createKiwiplyProvider.
    async aiDraft(/* { question, context, consent, task } */) { throw new NotSupportedError("aiDraft (Phase 5)"); }
    // Server-side metered AI resume parsing (opt-in). Implemented by createKiwiplyProvider.
    async aiParseResume(/* { text, fileBase64, fileMimeType, consent } */) { throw new NotSupportedError("aiParseResume"); }
    // Phase 10.1 — count-only fill telemetry. Implemented by createKiwiplyProvider.
    async recordFill(/* event */) { throw new NotSupportedError("recordFill"); }
    async recordFillCorrection(/* fillId */) { throw new NotSupportedError("recordFillCorrection"); }
    // Phase 10.3d — answers learned while applying, kept server-side as SUGGESTED profile values.
    async recordLearnedAnswers(/* [{fieldKey, value, context}] */) { throw new NotSupportedError("recordLearnedAnswers"); }
    // Phase 9.A5 — user bug report (auth optional). Implemented by createKiwiplyProvider.
    async submitBugReport(/* { message, category, url, appVersion, userAgent } */) { throw new NotSupportedError("submitBugReport (Phase 9)"); }
    // Release 1 / WP5 (docs/enterprise-v2/60 §6) — org workspaces. Every org call is the user's own
    // token + the orgId in the PATH; there is no workspace header and no tenant claim.
    async getAccount() { throw new NotSupportedError("getAccount"); }
    async assignedJobs(/* orgId */) { throw new NotSupportedError("assignedJobs"); }
    async listMarketerConsultants(/* orgId, q */) { throw new NotSupportedError("listMarketerConsultants"); }
    async saveForConsultant(/* orgId, body, idempotencyKey */) { throw new NotSupportedError("saveForConsultant"); }
    async linkOpportunity(/* orgId, opportunityId, { applicationId } */) { throw new NotSupportedError("linkOpportunity"); }
    async respondOpportunity(/* orgId, opportunityId, action, body */) { throw new NotSupportedError("respondOpportunity"); }
    // E7 / X12.9 "Prepare selected openings": one status event per job tab (OPENED, PREFILLED, NEEDS_INPUT,
    // SUBMIT_DETECTED, CLOSED, FAILED). Consultant tokens only; never page content or answers.
    async reportPrepareEvent(/* orgId, sessionId, { matchId, event, detail } */) { throw new NotSupportedError("reportPrepareEvent"); }
  }

  // ---- canonical DTO mapping (extension shapes <-> server wire format) ----
  // Server stores the bio as an opaque JSON string `payload`; resume structure
  // lives in `parsedJson`. These translate both directions and are the only place
  // that knows the server's field names.
  function bioToPayload(bio) { return JSON.stringify(bio || {}); }
  function payloadToBio(payload) {
    if (!payload) return null;
    try { return JSON.parse(payload); } catch (e) { return null; }
  }
  // Local-only resume fields the server doesn't need echoed back into parsedJson.
  function stripLocalResume(resume) {
    const r = Object.assign({}, resume);
    delete r.serverId; delete r.r2ObjectKey; delete r.status; delete r.hasFile; delete r.archived;
    delete r.starred; delete r.defaultResume;
    return r;
  }
  function resumeToDto(resume) {
    resume = resume || {};
    const dto = {
      label: resume.label || "Untitled resume",
      status: resume.status || "NEEDS_REVIEW",
      parsedJson: JSON.stringify(stripLocalResume(resume)),
    };
    if (resume.serverId != null) dto.id = resume.serverId;
    if (resume.r2ObjectKey != null) dto.r2ObjectKey = resume.r2ObjectKey;
    return dto;
  }
  function dtoToResume(dto) {
    dto = dto || {};
    let content = {};
    try { content = JSON.parse(dto.parsedJson || "{}") || {}; } catch (e) { content = {}; }
    return Object.assign(content, {
      serverId: dto.id,
      label: dto.label,
      status: dto.status,
      r2ObjectKey: dto.r2ObjectKey,
      archived: dto.archived,
      starred: dto.starred,
      defaultResume: dto.defaultResume,
    });
  }
  // Application (the tracker entry) <-> server ApplicationDTO. Only fields the caller
  // actually set are sent, so a partial update (e.g. just {status}) stays partial.
  // The picked resume is referenced by its server id; the server links the FK.
  function applicationToDto(app) {
    app = app || {};
    const dto = {};
    if (app.serverId != null) dto.id = app.serverId;
    if (app.company != null) dto.company = app.company;
    const role = app.roleTitle != null ? app.roleTitle : app.role;
    if (role != null) dto.roleTitle = role;
    if (app.jobUrl != null) dto.jobUrl = app.jobUrl;
    if (app.location != null) dto.location = app.location;
    if (app.jobType != null) dto.jobType = app.jobType;
    if (app.jobMode != null) dto.jobMode = app.jobMode;
    if (app.email != null) dto.email = app.email;
    if (app.salary != null) dto.salary = app.salary;
    if (app.externalJobId != null) dto.externalJobId = app.externalJobId;
    if (app.atsPlatform != null) dto.atsPlatform = app.atsPlatform;
    if (app.jobDescription != null) dto.jobDescription = app.jobDescription;
    if (app.status != null) dto.status = app.status;
    if (app.source != null) dto.source = app.source;
    if (app.submissionConfirmed != null) dto.submissionConfirmed = app.submissionConfirmed;
    if (app.appliedAt != null) dto.appliedAt = app.appliedAt;
    const resumeId = app.resumeId != null ? app.resumeId : (app.resume && app.resume.serverId);
    if (resumeId != null) dto.resume = { id: resumeId };
    return dto;
  }
  function dtoToApplication(dto) {
    dto = dto || {};
    return {
      serverId: dto.id,
      company: dto.company,
      roleTitle: dto.roleTitle,
      jobUrl: dto.jobUrl,
      location: dto.location,
      jobType: dto.jobType,
      jobMode: dto.jobMode,
      email: dto.email,
      salary: dto.salary,
      externalJobId: dto.externalJobId,
      atsPlatform: dto.atsPlatform,
      jobDescription: dto.jobDescription,
      status: dto.status,
      source: dto.source,
      submissionConfirmed: dto.submissionConfirmed,
      appliedAt: dto.appliedAt,
      createdAt: dto.createdAt,
      updatedAt: dto.updatedAt,
      resumeId: dto.resume ? dto.resume.id : undefined,
      resumeLabel: dto.resume ? dto.resume.label : undefined,
    };
  }
  // Field-cache entry <-> server FieldCacheDTO. Local updatedAt is epoch ms; the
  // server uses an ISO Instant — this boundary converts both directions.
  function fieldCacheToDto(entry) {
    entry = entry || {};
    const ms = typeof entry.updatedAt === "number" ? entry.updatedAt : Date.parse(entry.updatedAt);
    return {
      fieldKey: entry.fieldKey,
      contextHash: entry.contextHash,
      value: entry.value != null ? String(entry.value) : "",
      hitCount: entry.hitCount != null ? entry.hitCount : 0,
      updatedAt: new Date(Number.isFinite(ms) ? ms : 0).toISOString(),
    };
  }
  function dtoToFieldCache(dto) {
    dto = dto || {};
    const ms = Date.parse(dto.updatedAt);
    return {
      fieldKey: dto.fieldKey,
      contextHash: dto.contextHash,
      value: dto.value,
      hitCount: dto.hitCount != null ? dto.hitCount : 0,
      updatedAt: Number.isFinite(ms) ? ms : 0,
    };
  }

  // ---- org workspaces (WP5; contract doc 60 §4/§6) -----------------------------
  // GET /api/profile/version -> workspaces:[{orgId,name,consultant,marketer}]. Tolerates absence
  // (older server), junk rows and non-boolean flags: a row without a usable orgId is dropped.
  function dtoToWorkspace(dto) {
    if (!dto || typeof dto !== "object") return null;
    const orgId = Number(dto.orgId);
    if (!Number.isFinite(orgId) || orgId <= 0) return null;
    return { orgId, name: typeof dto.name === "string" && dto.name ? dto.name : "Organization", consultant: dto.consultant === true, marketer: dto.marketer === true };
  }
  function dtoToWorkspaces(list) {
    return Array.isArray(list) ? list.map(dtoToWorkspace).filter(Boolean) : [];
  }
  // GET /api/profile/version -> account:{kind,orgId,name,consultant,marketer} (separate enterprise
  // accounts, doc 19 §6.2). One account per session: personal, or one enterprise.
  // Tolerates an OLDER server for one release: with no usable `account`, derive it from the
  // legacy workspaces[] — the entry the session is for (hint.orgId), else the first one — unless
  // the session says it is personal. No account and no workspaces -> personal.
  // `hint` = the stored session record ({kind, orgId}); the server's own answer always wins.
  function dtoToAccount(raw, hint) {
    raw = raw || {};
    const a = raw.account;
    if (a && typeof a === "object" && (a.kind === "PERSONAL" || a.kind === "ENTERPRISE")) {
      if (a.kind === "PERSONAL") return { kind: "PERSONAL", orgId: null, name: null, consultant: false, marketer: false };
      const orgId = Number(a.orgId);
      if (Number.isFinite(orgId) && orgId > 0) {
        return { kind: "ENTERPRISE", orgId, name: typeof a.name === "string" && a.name ? a.name : "Organization", consultant: a.consultant === true, marketer: a.marketer === true };
      }
    }
    hint = hint || {};
    const list = dtoToWorkspaces(raw.workspaces);
    if (hint.kind !== "PERSONAL" && list.length) {
      const w = list.find((x) => hint.orgId != null && x.orgId === Number(hint.orgId)) || list[0];
      return { kind: "ENTERPRISE", orgId: w.orgId, name: w.name, consultant: w.consultant, marketer: w.marketer };
    }
    return { kind: "PERSONAL", orgId: null, name: null, consultant: false, marketer: false };
  }
  // ConOpportunityDTO -> the extension's canonical assigned-job shape (flat; only what the drawer shows).
  function dtoToAssignedJob(dto) {
    dto = dto || {};
    const job = dto.job || {};
    const by = dto.assignedBy || {};
    return {
      id: dto.id,
      state: dto.state,
      title: job.title,
      company: job.company,
      location: job.location,
      workMode: job.workMode,
      employmentType: job.employmentType,
      payLabel: job.payLabel,
      jobUrl: job.jobUrl,
      atsPlatform: job.atsPlatform,
      externalJobId: job.externalJobId,
      postedOn: job.postedOn,
      skills: Array.isArray(job.skills) ? job.skills : [],
      marketerNote: dto.marketerNote,
      assignedBy: by.name || "",
      assignedByMemberId: by.memberId,
      assignedAt: dto.assignedAt,
      priority: dto.priority,
      dueOn: dto.dueOn,
      infoRequest: dto.infoRequest,
      infoAnswer: dto.infoAnswer,
      appliedAt: dto.appliedAt,
      linkedApplicationId: dto.linkedApplicationId,
      allowedActions: Array.isArray(dto.allowedActions) ? dto.allowedActions : [],
      version: dto.version,
    };
  }
  // The consultant's lifecycle verbs -> the route segment under con/opportunities/{id}/.
  const RESPOND_ACTIONS = { viewed: "viewed", interest: "interest", decline: "decline", "request-info": "request-info" };
  const ASSIGNED_STATES = "ASSIGNED,VIEWED,INTERESTED,NEEDS_INFO";
  // saveForConsultant body: only the whitelisted keys the server accepts (it rejects unknown fields,
  // 400), and NEVER a description, state or appliedAt.
  const SAVE_KEYS = ["jobUrl", "title", "company", "location", "workMode", "employmentType", "payLabel", "payMin", "payMax", "payPeriod",
    "externalJobId", "atsPlatform", "postedOn", "skills", "keyInfo", "priority", "dueOn", "consultantIds"];
  function saveForConsultantToDto(body) {
    const out = {};
    body = body || {};
    for (const k of SAVE_KEYS) if (body[k] !== undefined && body[k] !== null && body[k] !== "") out[k] = body[k];
    return out;
  }

  // ---- token stores ------------------------------------------------------
  // In-memory store (default; also used by tests). Tokens: { access, refresh }.
  function memoryTokenStore(initial) {
    let tokens = initial || {};
    return {
      get: () => tokens,
      set: (t) => { tokens = t || {}; },
      clear: () => { tokens = {}; },
    };
  }
  // chrome.storage-backed store for the real extension (persists across reloads).
  function chromeTokenStore(key) {
    key = key || "trackingAuth";
    let cache = null;
    return {
      async get() {
        if (cache) return cache;
        cache = await new Promise((res) => chrome.storage.local.get(key, (o) => res((o && o[key]) || {})));
        return cache;
      },
      async set(t) {
        cache = t || {};
        await new Promise((res) => chrome.storage.local.set({ [key]: cache }, () => res(true)));
      },
      async clear() {
        cache = {};
        await new Promise((res) => chrome.storage.local.remove(key, () => res(true)));
      },
    };
  }

  // ---- the Dossier API provider -----------------------------------------
  function createKiwiplyProvider(opts) {
    opts = opts || {};
    let baseUrl = (opts.baseUrl || "").replace(/\/+$/, "");
    const doFetch = opts.fetch || ((...a) => fetch(...a));
    const store = opts.tokenStore || memoryTokenStore();

    // Path segments must be plain positive integers — never interpolate anything else into a URL.
    function idPath(v) {
      const n = Number(v);
      if (!Number.isInteger(n) || n <= 0) throw new ApiError(400, "Invalid id", { code: "VALIDATION" });
      return String(n);
    }

    const tokens = () => Promise.resolve(store.get());
    const setTokens = (t) => Promise.resolve(store.set(t));

    async function rawRequest(method, path, { body, accessToken, headers: extra } = {}) {
      if (!baseUrl) throw new ApiError(0, "No backend baseUrl configured");
      const headers = Object.assign({}, extra || {});
      if (body !== undefined) headers["Content-Type"] = "application/json";
      if (accessToken) headers["Authorization"] = "Bearer " + accessToken;
      const res = await doFetch(baseUrl + path, {
        method,
        headers,
        body: body !== undefined ? JSON.stringify(body) : undefined,
      });
      return res;
    }

    async function parse(res) {
      if (res.status === 204) return null;
      const text = res.text ? await res.text() : "";
      let json = null;
      if (text) { try { json = JSON.parse(text); } catch (e) { json = text; } }
      if (!res.ok) throw new ApiError(res.status, (json && json.detail) || ("Request failed (" + res.status + ")"), json);
      return json;
    }

    // Authenticated request with a single 401 -> refresh -> retry.
    async function request(method, path, { body, headers } = {}) {
      const t = await tokens();
      let res = await rawRequest(method, path, { body, headers, accessToken: t.access });
      if (res.status === 401 && t.refresh) {
        const ok = await tryRefresh();
        if (ok) {
          const t2 = await tokens();
          res = await rawRequest(method, path, { body, headers, accessToken: t2.access });
        }
      }
      return parse(res);
    }

    async function tryRefresh() {
      const t = await tokens();
      if (!t.refresh) return false;
      const res = await rawRequest("POST", "/api/refresh", { body: { refreshToken: t.refresh } });
      if (!res.ok) { await setTokens({}); return false; }
      const json = await parse(res);
      // The server rotates the refresh token on every refresh — store the new one (the
      // old one is now revoked); fall back to the current one if none is returned. Spread the
      // existing tokens so display-only fields (e.g. `username`, used by the drawer avatar) survive
      // the refresh instead of reverting to "your account".
      await setTokens({ ...t, access: json.accessToken, refresh: json.refreshToken || t.refresh });
      return true;
    }

    return {
      __proto__: TrackingProvider.prototype,

      configure({ baseUrl: b } = {}) { if (b != null) baseUrl = String(b).replace(/\/+$/, ""); },
      getBaseUrl() { return baseUrl; },

      async isAuthenticated() { return !!(await tokens()).access; },

      async register({ login, email, password }) {
        // JHipster register expects a ManagedUserVM; activation is handled server-side.
        return parse(await rawRequest("POST", "/api/register", { body: { login, email, password, langKey: "en" } }));
      },

      async login({ username, password }) {
        const json = await parse(await rawRequest("POST", "/api/authenticate", { body: { username, password } }));
        await setTokens({ access: json.accessToken, refresh: json.refreshToken });
        return json;
      },

      async refresh() {
        const ok = await tryRefresh();
        if (!ok) throw new ApiError(401, "Could not refresh session");
        return (await tokens()).access;
      },

      async logout() {
        // Revoke the refresh token server-side (best-effort) so it can't be replayed.
        const t = await tokens();
        if (t.refresh) {
          try { await rawRequest("POST", "/api/logout", { body: { refreshToken: t.refresh } }); } catch (e) { /* best-effort */ }
        }
        await setTokens({});
      },

      async pullProfile() {
        const t = await tokens();
        const res = await rawRequest("GET", "/api/profile", { accessToken: t.access });
        if (res.status === 404) return null;
        if (res.status === 401 && t.refresh && (await tryRefresh())) {
          const t2 = await tokens();
          const res2 = await rawRequest("GET", "/api/profile", { accessToken: t2.access });
          if (res2.status === 404) return null;
          const dto2 = await parse(res2);
          return dto2 ? payloadToBio(dto2.payload) : null;
        }
        const dto = await parse(res);
        return dto ? payloadToBio(dto.payload) : null;
      },

      async pushProfile(bio) {
        const dto = await request("PUT", "/api/profile", { body: { payload: bioToPayload(bio) } });
        return dto ? payloadToBio(dto.payload) : null;
      },

      // ---- profile version + plan (Phase 11.2, extended in 12.3) ----------------
      // GET /api/profile/version → { version, plan }. `version` is a short hash of what
      // pullProfile + listResumes would return; `plan` is FREE|PRO, carried here so the
      // extension learns about an upgrade inside a check it already makes.
      // Either field is null when the server doesn't send it — a null version makes the
      // caller pull to be safe, a null plan leaves the last known plan alone.
      // ---- Phase 13.1c: this month's AI meter --------------------------------
      // { metered: "budget", used: <percent>, limit: 100, resetsAt } for Pro (never dollars), or
      // { metered: "count", used: <parses>, limit: <quota>, resetsAt } for Free.
      async aiUsage() {
        return request("GET", "/api/ai/usage");
      },

      // ---- Phase 13.2: which resume fits this job? (Pro) -----------------------
      // { best:{resumeId,label,score,why}, scores:[…], cached } | { disabled } | { consentRequired }
      // | { quotaExceeded, resetsAt } | { noResumes } | { noJobDescription }; 402 PRO_REQUIRED on Free.
      // `resumeId` is the SERVER id — map it back through a local resume's `serverId`.
      async resumeMatch({ jobDescription, role, company, consent } = {}) {
        return request("POST", "/api/ai/resume-match", {
          body: { jobDescription: String(jobDescription || "").slice(0, 20000), role: role || "", company: company || "", consent: consent !== false },
        });
      },

      // ---- Phase 13.3: the job-fit panel (Pro) ----------------------------------
      // { fit:{resumeId,label,score,summary,matched[],missing[],redFlags[]}, cached } | { disabled }
      // | { consentRequired } | { quotaExceeded, resetsAt } | { noResume } | { noJobDescription };
      // 402 PRO_REQUIRED on Free; 404 for a resume that isn't the user's. `resumeId` = SERVER id.
      async jobFit({ resumeId, jobDescription, role, company, consent } = {}) {
        return request("POST", "/api/ai/job-fit", {
          body: {
            resumeId: resumeId == null ? null : Number(resumeId),
            jobDescription: String(jobDescription || "").slice(0, 20000),
            role: role || "",
            company: company || "",
            consent: consent !== false,
          },
        });
      },

      async profileVersion() {
        const r = (await request("GET", "/api/profile/version")) || {};
        return {
          version: typeof r.version === "string" && r.version ? r.version : null,
          plan: typeof r.plan === "string" && r.plan ? r.plan : null,
          // The connected account (doc 19 §6.2); derived from the legacy workspaces[] on an older server.
          account: dtoToAccount(r, await tokens()),
        };
      },

      // ---- the connected account ------------------------------------------------
      // The ONLY extension-side read of what the account is and may do (its role flags).
      async getAccount() {
        return (await this.profileVersion()).account;
      },

      // Consultant: the jobs a marketer assigned to ME (the server resolves "me" from the token; the
      // consultant id is never sent). -> [assigned job]. Tolerates a bare array as well as {items,total}.
      async assignedJobs(orgId) {
        const r = await request("GET", "/api/orgs/" + idPath(orgId) + "/con/opportunities?state=" + ASSIGNED_STATES);
        const items = Array.isArray(r) ? r : (r && Array.isArray(r.items) ? r.items : []);
        return items.map(dtoToAssignedJob);
      },

      // Marketer: the consultants this marketer may assign to (id + name only — never a profile).
      // GET mkt/opportunities/options -> { consultants:[{id,name}], jobs:[…] } (jobs ignored).
      async listMarketerConsultants(orgId, q) {
        const qs = q ? "?q=" + encodeURIComponent(String(q)) : "";
        const r = (await request("GET", "/api/orgs/" + idPath(orgId) + "/mkt/opportunities/options" + qs)) || {};
        return (Array.isArray(r.consultants) ? r.consultants : [])
          .map((c) => ({ id: Number(c && c.id), name: String((c && c.name) || "") }))
          .filter((c) => Number.isFinite(c.id));
      },

      // Marketer: save a trimmed capture for 1..20 consultants. `idempotencyKey` (a UUID) is REQUIRED —
      // a retry of the same save must not duplicate. -> { jobId, existingJob, results:[{consultantId,
      // opportunityId, existing, reason?}] }.
      async saveForConsultant(orgId, body, idempotencyKey) {
        if (!idempotencyKey) throw new ApiError(400, "Idempotency-Key is required", { code: "IDEMPOTENCY_KEY_MISSING" });
        const r = (await request("POST", "/api/orgs/" + idPath(orgId) + "/mkt/opportunities/from-extension", {
          body: saveForConsultantToDto(body),
          headers: { "Idempotency-Key": String(idempotencyKey) },
        })) || {};
        return {
          jobId: r.jobId,
          existingJob: r.existingJob === true,
          results: (Array.isArray(r.results) ? r.results : []).map((x) => ({
            consultantId: x.consultantId, opportunityId: x.opportunityId, existing: x.existing === true, reason: x.reason || undefined,
          })),
        };
      },

      // Consultant: "I applied" / the submit link. The consultant is the only actor that can do this.
      // { applicationId } is optional — without one the server records the single fact "applied".
      async linkOpportunity(orgId, opportunityId, { applicationId } = {}) {
        const body = applicationId != null ? { applicationId: Number(applicationId) } : {};
        const r = await request("POST", "/api/orgs/" + idPath(orgId) + "/con/opportunities/" + idPath(opportunityId) + "/applied", { body });
        return r ? dtoToAssignedJob(r) : null;
      },

      // Consultant: viewed | interest | decline {reason,note?} | request-info {question}.
      async respondOpportunity(orgId, opportunityId, action, body) {
        const seg = RESPOND_ACTIONS[action];
        if (!seg) throw new ApiError(400, "Unknown opportunity action: " + action, { code: "VALIDATION" });
        const r = await request("POST", "/api/orgs/" + idPath(orgId) + "/con/opportunities/" + idPath(opportunityId) + "/" + seg, { body: body || {} });
        return r ? dtoToAssignedJob(r) : null;
      },

      // Consultant: one status event of a "Prepare selected" batch. POST
      // /api/orgs/{orgId}/con/prepare/{sessionId}/events {matchId, event, detail?}. The caller has
      // already validated the shapes (JAF.prepareBatch); the session id is still encoded as a path
      // segment, and detail is cut to 200 characters here as the last line of defence.
      async reportPrepareEvent(orgId, sessionId, { matchId, event, detail } = {}) {
        const sid = String(sessionId == null ? "" : sessionId);
        if (!/^[A-Za-z0-9_-]{1,80}$/.test(sid)) throw new ApiError(400, "Invalid session id", { code: "VALIDATION" });
        const body = { matchId, event };
        if (detail) body.detail = String(detail).slice(0, 200);
        await request("POST", "/api/orgs/" + idPath(orgId) + "/con/prepare/" + encodeURIComponent(sid) + "/events", { body });
        return true;
      },

      async listResumes() {
        const dtos = (await request("GET", "/api/profile/resumes")) || [];
        return dtos.map(dtoToResume);
      },

      async pushResume(resume) {
        const dto = resumeToDto(resume);
        const saved = resume && resume.serverId != null
          ? await request("PUT", "/api/profile/resumes/" + resume.serverId, { body: dto })
          : await request("POST", "/api/profile/resumes", { body: dto });
        return dtoToResume(saved);
      },

      async deleteResume(serverId) {
        await request("DELETE", "/api/profile/resumes/" + serverId);
        return true;
      },

      // Archive (don't delete) a resume an application may still reference. Uses the
      // resume sync endpoint's partial update — only the archived flag is sent.
      async archiveResume(serverId, archived) {
        const saved = await request("PUT", "/api/profile/resumes/" + serverId, { body: { archived: archived !== false } });
        return dtoToResume(saved);
      },

      // Create a resume row from a raw metadata object (Phase 3b on-the-fly upload). Unlike
      // pushResume (which serializes a full local resume into parsedJson), this sends exactly
      // the given fields — so { label, status: "NEEDS_REVIEW" } stores a file-only resume with
      // no parsed structure ("attach raw for future reference").
      async createResume(meta) {
        const saved = await request("POST", "/api/profile/resumes", { body: meta || {} });
        return dtoToResume(saved);
      },

      // Convert the freshly-uploaded row into the same Builder document the web owner flow creates.
      // This remains an owner-scoped call; the server's extension route allow-list does not grant
      // the marketer act-for document-import surface.
      async importUploadedResume(serverId) {
        return request("POST", "/api/profile/resumes/" + idPath(serverId) + "/doc/import");
      },

      // Upload the resume's file bytes (multipart) to the owner-scoped endpoint, with the
      // same single 401 -> refresh -> retry as request(). On-the-fly upload (Phase 3b):
      // create the resume row (createResume/pushResume), then send its file here. fileBlob is a Blob/File.
      async uploadResumeFile(serverId, fileBlob, fileName) {
        const form = new FormData();
        form.append("file", fileBlob, fileName || (fileBlob && fileBlob.name) || "resume");
        const send = async (access) => {
          const headers = {};
          if (access) headers["Authorization"] = "Bearer " + access;
          // No Content-Type — the browser sets multipart/form-data with the boundary.
          return doFetch(baseUrl + "/api/resumes/" + serverId + "/file", { method: "POST", headers, body: form });
        };
        let t = await tokens();
        let res = await send(t.access);
        if (res.status === 401 && t.refresh && (await tryRefresh())) {
          t = await tokens();
          res = await send(t.access);
        }
        return parse(res);
      },

      // Download the file stored for one of the user's resumes (GET /api/resumes/{id}/file). The mirror
      // is pull-only, and this is a pull: a resume uploaded on the web gets its bytes cached locally so the
      // fill can attach it, exactly like one uploaded in the drawer. -> { blob, fileName } or null when the
      // resume has no file (404). Same single 401 -> refresh -> retry as request().
      async downloadResumeFile(serverId) {
        const id = idPath(serverId);
        const send = async (access) => {
          const headers = {};
          if (access) headers["Authorization"] = "Bearer " + access;
          return doFetch(baseUrl + "/api/resumes/" + id + "/file", { method: "GET", headers });
        };
        let t = await tokens();
        let res = await send(t.access);
        if (res.status === 401 && t.refresh && (await tryRefresh())) {
          t = await tokens();
          res = await send(t.access);
        }
        if (res.status === 404) return null;
        if (!res.ok) throw new ApiError(res.status, "Request failed (" + res.status + ")");
        const blob = await res.blob();
        const type = (blob && blob.type) || (res.headers && res.headers.get && res.headers.get("content-type")) || "";
        const disposition = (res.headers && res.headers.get && res.headers.get("content-disposition")) || "";
        const m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition);
        let fileName = m ? decodeURIComponent(m[1]).trim() : "";
        // The server names the download after the label, without an extension: add the one the type implies.
        if (fileName && !/\.[a-z0-9]{2,5}$/i.test(fileName)) {
          const ext = /wordprocessingml/i.test(type) ? ".docx" : /msword/i.test(type) ? ".doc" : /text\/plain/i.test(type) ? ".txt" : ".pdf";
          fileName += ext;
        }
        return { blob, fileName: fileName || "resume.pdf", type };
      },

      // Upload a one-off PDF attached to a single application (Phase 3d "don't add to list").
      // Multipart with the same single 401 -> refresh -> retry as uploadResumeFile.
      async uploadApplicationAttachment(serverId, fileBlob, fileName) {
        const form = new FormData();
        form.append("file", fileBlob, fileName || (fileBlob && fileBlob.name) || "resume");
        const send = async (access) => {
          const headers = {};
          if (access) headers["Authorization"] = "Bearer " + access;
          return doFetch(baseUrl + "/api/profile/applications/" + serverId + "/attachment", { method: "POST", headers, body: form });
        };
        let t = await tokens();
        let res = await send(t.access);
        if (res.status === 401 && t.refresh && (await tryRefresh())) {
          t = await tokens();
          res = await send(t.access);
        }
        return parse(res);
      },

      // ---- application tracking (Phase 3) ---------------------------------
      // pushApplication is an UPSERT: the server dedups on externalJobId/jobUrl, so
      // re-filling the same job updates the same entry instead of adding a new one.
      async pushApplication(app) {
        const saved = await request("POST", "/api/profile/applications", { body: applicationToDto(app) });
        return dtoToApplication(saved);
      },

      async listApplications() {
        const dtos = (await request("GET", "/api/profile/applications")) || [];
        return dtos.map(dtoToApplication);
      },

      async updateApplication(serverId, changes) {
        const saved = await request("PUT", "/api/profile/applications/" + serverId, { body: applicationToDto(changes || {}) });
        return dtoToApplication(saved);
      },

      async deleteApplication(serverId) {
        await request("DELETE", "/api/profile/applications/" + serverId);
        return true;
      },

      // ---- field cache (Phase 4) ------------------------------------------
      // Push the local learned answers and pull back the merged set (server dedups on
      // fieldKey+contextHash, last-write-wins + max hitCount).
      async syncFieldCache(entries) {
        const body = (entries || []).map(fieldCacheToDto);
        const merged = (await request("POST", "/api/profile/field-caches/sync", { body })) || [];
        return merged.map(dtoToFieldCache);
      },

      // ---- server-side AI drafting (Phase 5) ------------------------------
      // Opt-in + metered on the server's key. Returns the raw server result:
      // { answer, used, quota, resetsAt } | { disabled } | { consentRequired } | { quotaExceeded, used, quota, resetsAt }.
      // For a Pro budget (13.1b) `used` is a percentage and `quota` is 100.
      // `task` (13.1a) tells the server what the call is for — draft | pick | map | enrich — so each
      // kind gets instructions written for it and is metered as itself. Omitted = draft.
      async aiDraft({ question, context, consent, task } = {}) {
        return request("POST", "/api/ai/draft", { body: { question, context: context || "", consent: consent !== false, task: task || "draft" } });
      },

      // ---- fill telemetry (Phase 10.1) ------------------------------------
      // Counts only: an ATS family, an adapter id and small integers (see fill-telemetry.js).
      // The server answers 204 either way and re-enforces the vocabulary.
      async recordFill(event) {
        return request("POST", "/api/telemetry/fills", { body: event });
      },
      async recordFillCorrection(fillId) {
        return request("POST", "/api/telemetry/fills/" + encodeURIComponent(String(fillId || "")) + "/correction");
      },

      // ---- Phase 10.3d: learned answers → suggested profile values ------------
      // Never written to the profile: the server keeps them as suggestions the user reviews on
      // the web. `context` is a salted hash of the application page, never its address.
      async recordLearnedAnswers(answers) {
        return request("POST", "/api/profile/suggestions", { body: Array.isArray(answers) ? answers : [] });
      },

      // ---- server-side AI resume parsing ----------------------------------
      // Same gating/metering as aiDraft (one parse = one AI credit). Send extracted
      // text only: an original file cannot be scrubbed safely before the provider call.
      // Returns:
      // { parsed, used, quota } | { disabled } | { consentRequired } | { quotaExceeded }.
      async aiParseResume({ text, fileBase64, consent } = {}) {
        if (fileBase64) throw new Error("Send extracted resume text instead of the original file.");
        return request("POST", "/api/ai/parse-resume", { body: { text: text || "", consent: consent !== false } });
      },

      // ---- bug report (Phase 9.A5) ----------------------------------------
      // Auth-optional: attach the access token if we have one (so the report is attributed to
      // the user) but the endpoint is public, so an unconnected extension can still report.
      // Diagnostic fields (url/userAgent) must be omitted by the caller unless the user consented.
      async submitBugReport({ message, category, url, appVersion, userAgent } = {}) {
        const t = await tokens();
        const body = { source: "extension", message, category, url, appVersion, userAgent };
        return parse(await rawRequest("POST", "/api/bug-reports", { body, accessToken: t.access }));
      },
    };
  }

  JAF.tracking = {
    TrackingProvider,
    ApiError,
    NotSupportedError,
    createKiwiplyProvider,
    memoryTokenStore,
    chromeTokenStore,
    // exposed for tests
    bioToPayload, payloadToBio, resumeToDto, dtoToResume, applicationToDto, dtoToApplication,
    fieldCacheToDto, dtoToFieldCache,
    dtoToWorkspace, dtoToWorkspaces, dtoToAccount, dtoToAssignedJob, saveForConsultantToDto, ASSIGNED_STATES,
  };
})();
