// Point 1.7: synthetic sensitive values must not cross the extension's AI boundary.
const path = require("path");
const { pathToFileURL } = require("url");
const JSZip = require("jszip");
const { makeWindow, load } = require("./harness");

const SSN = "123-45-6789";
const DOB = "04/05/1990";
const TAX_ID = "12-3456789";
const SCRUBBED = "[removed]";
const DOCX_TEXT = Array(40).fill("Engineer built reliable systems for customers").join(" ") + ` Tax ID: ${TAX_ID}`;
const OCR_TEXT = Array(40).fill("Engineer built reliable systems for customers").join(" ") + ` SSN: ${SSN} DOB: ${DOB}`;
const PARSED = { summary: "ok", skills: [], experience: [], education: [], languages: [], projects: [] };
const SENSITIVE_PARSED = { ...PARSED, summary: `SSN ${SSN} DOB ${DOB}` };

let pass = 0;
let fail = 0;
const failures = [];
function ok(name, condition, detail) {
  if (condition) pass++;
  else { fail++; failures.push(name + (detail ? " -> " + detail : "")); }
}

function redact(text) {
  return String(text || "")
    .replaceAll(SSN, SCRUBBED)
    .replaceAll(DOB, SCRUBBED)
    .replaceAll(TAX_ID, SCRUBBED);
}

function boot() {
  const w = makeWindow();
  w.JAF = {};
  w.JAF.sensitive = { redact };
  w.JAF.tracking = { chromeTokenStore: () => ({}) };
  const serverCalls = [];
  w.JAF.sync = {
    providerFromSettings: () => ({
      isAuthenticated: async () => true,
      aiParseResume: async (body) => {
        serverCalls.push(body);
        return { parsed: PARSED };
      },
    }),
  };
  load(w, "src/lib/parser-core.js");
  return { w, serverCalls };
}

async function makeDocx() {
  const zip = new JSZip();
  zip.file("word/document.xml", "synthetic");
  const bytes = await zip.generateAsync({ type: "uint8array" });
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
}

async function run() {
  {
    const { w } = boot();
    const calls = [];
    w.fetch = async (_url, init) => {
      calls.push(JSON.parse(init.body));
      return { ok: true, json: async () => ({ content: [{ type: "text", text: JSON.stringify(SENSITIVE_PARSED) }] }) };
    };
    load(w, "src/lib/parser.js");
    const text = `Engineer\nSSN: ${SSN}\nDOB: ${DOB}`;
    const file = new w.File([text], "resume.txt", { type: "text/plain" });
    Object.defineProperty(file, "text", { value: async () => text });
    const parsed = await w.JAF.parser.parse(file, { llmEnabled: true, apiKey: "synthetic-key" });
    const sent = JSON.stringify(calls);
    ok("BYO-key text is scrubbed before Anthropic", !sent.includes(SSN) && !sent.includes(DOB) && sent.includes(SCRUBBED), sent);
    ok("BYO-key parser keeps scrubbed raw text", !String(parsed.__rawText).includes(SSN), parsed.__rawText);
    ok("BYO-key provider output is scrubbed before the extension sees it", !String(parsed.summary).includes(SSN) && !String(parsed.summary).includes(DOB), parsed.summary);
  }

  {
    const { w, serverCalls } = boot();
    w.JSZip = JSZip;
    w.mammoth = { extractRawText: async () => ({ value: DOCX_TEXT }) };
    load(w, "src/lib/parser.js");
    const bytes = await makeDocx();
    const file = new w.File([bytes], "resume.docx", { type: "application/vnd.openxmlformats-officedocument.wordprocessingml.document" });
    Object.defineProperty(file, "arrayBuffer", { value: async () => bytes });
    await w.JAF.parser.parse(file, { serverAiEnabled: true, serverAiConsent: true, apiBaseUrl: "https://api.invalid" });
    const sent = JSON.stringify(serverCalls);
    ok("DOCX text is scrubbed before server AI", !sent.includes(TAX_ID) && sent.includes(SCRUBBED), sent);
  }

  {
    const { w, serverCalls } = boot();
    w.chrome.runtime.getURL = (p) => pathToFileURL(path.join(__dirname, "fixtures", p)).href;
    w.JAF.resumeOcr = { ocrPdfDocument: async () => OCR_TEXT };
    load(w, "src/lib/parser.js");
    const bytes = new TextEncoder().encode("synthetic image-only PDF");
    const file = new w.File([bytes], "scanned-resume.pdf", { type: "application/pdf" });
    Object.defineProperty(file, "arrayBuffer", { value: async () => bytes.buffer });
    await w.JAF.parser.parse(file, { serverAiEnabled: true, serverAiConsent: true, apiBaseUrl: "https://api.invalid" });
    const sent = JSON.stringify(serverCalls);
    ok("OCR text is scrubbed before server AI", !sent.includes(SSN) && !sent.includes(DOB) && sent.includes(SCRUBBED), sent);
  }

  {
    const { w, serverCalls } = boot();
    w.chrome.runtime.getURL = (p) => pathToFileURL(path.join(__dirname, "fixtures", p)).href;
    w.JAF.resumeOcr = { ocrPdfDocument: async () => "" };
    load(w, "src/lib/parser.js");
    const bytes = new TextEncoder().encode("synthetic unreadable PDF");
    const file = new w.File([bytes], "unreadable-resume.pdf", { type: "application/pdf" });
    Object.defineProperty(file, "arrayBuffer", { value: async () => bytes.buffer });
    await w.JAF.parser.parse(file, { serverAiEnabled: true, serverAiConsent: true, apiBaseUrl: "https://api.invalid" });
    ok("uninspectable PDF is not sent as raw bytes", serverCalls.length === 0, JSON.stringify(serverCalls));
  }
}

run().then(() => {
  console.log(`\n[parser-sensitive] ${pass} passed, ${fail} failed`);
  if (failures.length) { failures.forEach((f) => console.log("  x " + f)); process.exit(1); }
  console.log("[parser-sensitive] All green.");
}).catch((error) => {
  console.error(error);
  process.exit(1);
});
