// Point 2.1: an explicit job.resumeId must fail closed when that exact resume
// cannot be loaded. It must never silently switch to another resume.
const fs = require("fs");
const path = require("path");
const { makeWindow } = require("./harness");

const source = fs.readFileSync(path.join(__dirname, "..", "src/background/service-worker.js"), "utf8");
const start = source.indexOf("async function blobToBase64");
const end = source.indexOf("let _batch = null");
if (start < 0 || end < 0) throw new Error("service-worker resume-selection seam not found");
const resumeSelectionCode = source.slice(start, end);

let pass = 0;
let fail = 0;
const failures = [];
function ok(name, condition, detail) {
  if (condition) pass++;
  else { fail++; failures.push(name + (detail ? " -> " + detail : "")); }
}

function boot({ resumes, settings, downloadResumeFile, getResumeFile } = {}) {
  const w = makeWindow();
  const downloaded = [];
  const records = resumes || [
    { id: "pinned", serverId: 99, label: "Tailored for Acme", hasFile: false },
    { id: "fallback", serverId: 12, label: "General resume", hasFile: true },
  ];
  w.JAF = {
    storage: {
      getBio: async () => ({ firstName: "Cora", email: "cora@example.test" }),
      getResumes: async () => records,
      getSettings: async () => settings || { lastResumeId: "fallback" },
      getResumeFile: async (id) => (getResumeFile ? getResumeFile(id) : null),
    },
    sync: {
      chooseResume: (list) => list.find((r) => r && !r.archived && r.serverId === 12) || null,
      ensureResumeFile: async (_provider, _storage, resume) => resume,
    },
  };
  w.runVersionCheck = async () => {};
  w.trackingProvider = async () => ({
    downloadResumeFile: async (id) => {
      downloaded.push(id);
      if (downloadResumeFile) return downloadResumeFile(id);
      throw new Error("offline");
    },
  });
  w.eval(`var trackingProvider = globalThis.trackingProvider; var runVersionCheck = globalThis.runVersionCheck;\n${resumeSelectionCode}\nglobalThis.__loadBatchMirror = loadBatchMirror;`);
  return { w, downloaded };
}

async function run() {
  {
    const { w } = boot({
      resumes: [
        { id: "pinned", serverId: 99, label: "Tailored for Acme", hasFile: true },
        { id: "fallback", serverId: 12, label: "General resume", hasFile: true },
      ],
      getResumeFile: async () => ({ type: "application/pdf", size: 1, arrayBuffer: async () => new Uint8Array([1, 2, 3]).buffer }),
    });
    const result = await w.__loadBatchMirror({ resumeId: 99 });
    ok("available pinned resume is selected exactly", result.resume && result.resume.serverId === 99 && !result.resumeBlocked, JSON.stringify(result));
  }

  {
    const { w } = boot();
    const result = await w.__loadBatchMirror({});
    ok("no explicit resume keeps normal default selection", result.resume && result.resume.serverId === 12 && !result.resumeBlocked, JSON.stringify(result));
  }

  {
    const { w, downloaded } = boot();
    const result = await w.__loadBatchMirror({ resumeId: 99 });
    ok("missing pinned resume is blocked", result.resumeBlocked && result.resumeBlocked.resumeId === 99, JSON.stringify(result));
    ok("missing pinned resume never falls back to another resume", !result.resume || result.resume.serverId !== 12, JSON.stringify(result));
    ok("missing pinned resume attempts the requested id only", downloaded.length === 1 && downloaded[0] === 99, JSON.stringify(downloaded));
  }

  {
    const { w } = boot({
      resumes: [
        { id: "archived", serverId: 99, label: "Archived tailored resume", archived: true, hasFile: true },
        { id: "fallback", serverId: 12, label: "General resume", hasFile: true },
      ],
      getResumeFile: async () => new w.Blob(["synthetic pdf"], { type: "application/pdf" }),
    });
    const result = await w.__loadBatchMirror({ resumeId: 99 });
    ok("archived pinned resume is blocked", result.resumeBlocked && result.resumeBlocked.resumeId === 99, JSON.stringify(result));
    ok("archived pinned resume never falls back", !result.resume || result.resume.serverId !== 12, JSON.stringify(result));
  }
}

run().then(() => {
  console.log(`\n[resume-pinning] ${pass} passed, ${fail} failed`);
  if (failures.length) { failures.forEach((f) => console.log("  x " + f)); process.exit(1); }
  console.log("[resume-pinning] All green.");
}).catch((error) => {
  console.error(error);
  process.exit(1);
});
