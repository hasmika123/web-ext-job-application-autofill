/* parser.js — turn an uploaded resume file into structured fields (extension side).
 * Runs on the options page. Attaches to window.JAF.parser.
 * Text extraction: pdf.js (PDF) / mammoth (DOCX) / plain read (TXT) — this is the
 * environment-coupled half (chrome.runtime, window.mammoth, fetch). The pure text→
 * structure logic (heuristicStructure / parseBio) lives in the SHARED `parser-core.js`
 * module (JAF.parserCore), which the web app imports too; this file delegates to it.
 * Load order: parser-core.js must load before parser.js.
 */
(function () {
  const JAF = (window.JAF = window.JAF || {});

  async function extractText(file) {
    const name = (file.name || "").toLowerCase();
    if (name.endsWith(".pdf") || file.type === "application/pdf") return extractPdf(file);
    if (name.endsWith(".docx")) return extractDocx(file);
    if (name.endsWith(".txt") || file.type === "text/plain") return file.text();
    if (name.endsWith(".doc")) throw new Error("Legacy .doc isn't supported — please save as .docx or PDF.");
    // last resort: try as text
    return file.text();
  }

  async function extractPdf(file) {
    const pdfjs = await import(chrome.runtime.getURL("vendor/pdf.min.mjs"));
    pdfjs.GlobalWorkerOptions.workerSrc = chrome.runtime.getURL("vendor/pdf.worker.min.mjs");
    const buf = await file.arrayBuffer();
    const doc = await pdfjs.getDocument({ data: buf }).promise;
    let out = "";
    for (let p = 1; p <= doc.numPages; p++) {
      const page = await doc.getPage(p);
      const content = await page.getTextContent();
      // Column-aware reconstruction via the shared core, so two-column resumes read
      // column-by-column instead of interleaving the sidebar into the main column.
      const items = content.items
        .filter((it) => it.str)
        .map((it) => ({ x: it.transform[4], y: it.transform[5], w: it.width, str: it.str }));
      out += JAF.parserCore.reconstructPdfText(items) + "\n\n";
    }
    const extracted = out.trim();
    if (!JAF.parserCore.looksGarbled(extracted) || !JAF.resumeOcr) return extracted;

    // Keep OCR local. If the optional bundled adapter cannot run, preserve the
    // extracted text so the existing server-AI opt-in/fallback behavior remains intact.
    try {
      const ocrText = await JAF.resumeOcr.ocrPdfDocument(doc);
      return ocrText || extracted;
    } catch {
      return extracted;
    }
  }

  async function extractDocx(file) {
    if (!window.mammoth) throw new Error("DOCX support not loaded.");
    const buf = await file.arrayBuffer();
    const res = await window.mammoth.extractRawText({ arrayBuffer: buf });
    const body = (res.value || "").trim();
    const JSZip = globalThis.JSZip;
    if (!JSZip) throw new Error("DOCX ZIP support not loaded.");
    const zip = await JSZip.loadAsync(buf);
    const partPaths = Object.keys(zip.files)
      .filter((path) => /^word\/(?:header|footer)\d+\.xml$/i.test(path))
      .sort((a, b) => a.localeCompare(b, undefined, { numeric: true }));
    const parts = [];
    for (const path of partPaths) {
      const entry = zip.file(path);
      if (!entry) continue;
      const text = JAF.parserCore.extractWordXmlText(await entry.async("text"));
      if (text && !parts.includes(text)) parts.push(text);
    }
    const document = zip.file("word/document.xml");
    const textBoxes = document
      ? JAF.parserCore.extractWordTextBoxText(await document.async("text"))
      : "";
    if (textBoxes && !parts.includes(textBoxes)) parts.push(textBoxes);
    return [parts.join("\n"), body].filter(Boolean).join("\n\n").trim();
  }

  // Structuring is delegated to the shared core module.
  function heuristicStructure(text) {
    return JAF.parserCore.heuristicStructure(text);
  }
  function parseBio(text) {
    return JAF.parserCore.parseBio(text);
  }

  // The panel engine installs this from the shared @kiwiply/ui sensitive-patterns
  // implementation before this classic script loads. AI parsing fails closed when
  // the bridge is unavailable; local parsing can still run in isolated unit tests.
  function redactText(text, required) {
    const redact = JAF.sensitive && JAF.sensitive.redact;
    if (typeof redact !== "function") {
      if (required) throw new Error("Privacy scrubber unavailable.");
      return String(text == null ? "" : text);
    }
    return redact(String(text == null ? "" : text));
  }

  function scrubStructured(value) {
    if (typeof value === "string") return redactText(value, true);
    if (Array.isArray(value)) return value.map(scrubStructured);
    if (value && typeof value === "object") {
      return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, scrubStructured(item)]));
    }
    return value;
  }

  // --- LLM structuring (optional) ------------------------------------------
  async function llmStructure(text, apiKey) {
    const system =
      "You parse resume text into JSON. Return ONLY valid JSON, no prose, no markdown fences. " +
      'Schema: {"summary":string,"skills":string[],"experience":[{"company":string,"title":string,' +
      '"location":string,"startDate":string,"endDate":string,"current":boolean,"bullets":string[]}],' +
      '"education":[{"school":string,"degree":string,"field":string,"location":string,"startDate":string,"endDate":string,"gpa":string}],' +
      '"languages":[{"name":string,"proficiency":string}],' +
      '"projects":[{"name":string,"bullets":string[]}]}. ' +
      "Put each job's title and company in SEPARATE fields (never combine them). Split date ranges into startDate and endDate; set current=true for present/ongoing. " +
      "Personal/side PROJECTS go in projects, NOT in experience. Technical skills/technologies listed under a project belong in skills, not in the project. Keep each experience AND project bullet as a separate bullets[] entry. " +
      "The 'school' field is the institution NAME ONLY — put the campus city/state in 'location' and the graduation date in 'endDate', never inside 'school'. " +
      "Programming languages (e.g. Python, Java, C++) listed under a technical-skills heading are skills, NOT spoken languages; only real spoken languages go in 'languages'. " +
      "Use empty strings/arrays when unknown. Do not invent facts.";
    const res = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-api-key": apiKey,
        "anthropic-version": "2023-06-01",
        "anthropic-dangerous-direct-browser-access": "true",
      },
      body: JSON.stringify({
        model: "claude-sonnet-4-6",
        max_tokens: 2000,
        system,
        messages: [{ role: "user", content: "Resume text:\n\n" + text.slice(0, 18000) }],
      }),
    });
    if (!res.ok) {
      throw new Error("AI parser returned HTTP " + res.status);
    }
    const data = await res.json();
    const raw = (data.content || []).filter((b) => b.type === "text").map((b) => b.text).join("").trim();
    const clean = raw.replace(/^```json\s*/i, "").replace(/```$/i, "").trim();
    const parsed = JSON.parse(clean);
    return {
      summary: parsed.summary || "",
      skills: Array.isArray(parsed.skills) ? parsed.skills : [],
      experience: Array.isArray(parsed.experience) ? parsed.experience : [],
      education: Array.isArray(parsed.education) ? parsed.education : [],
      languages: Array.isArray(parsed.languages) ? parsed.languages : [],
      projects: Array.isArray(parsed.projects) ? parsed.projects : [],
    };
  }

  // --- Server-side structuring (Dossier AI, opt-in) -------------------------
  // Same opt-in + consent as answer drafting (Options → Settings). Sends only
  // scrubbed extracted text to POST /api/ai/parse-resume on the server's key.
  // An unreadable file cannot be inspected safely, so it fails closed and parse()
  // falls back to the local result without sending the original bytes.
  async function serverStructure(text, settings) {
    const provider = JAF.sync.providerFromSettings(settings, JAF.tracking.chromeTokenStore());
    if (!(await provider.isAuthenticated())) throw new Error("not connected");
    const core = JAF.parserCore;
    if (core.looksGarbled(text)) throw new Error("AI parsing requires readable extracted text.");
    const r = await provider.aiParseResume({ text: core.cleanForLlm(text), consent: true });
    if (!r || !r.parsed) {
      if (r && r.quotaExceeded) {
        // 13.1b: a Pro budget comes back as a percentage + reset date; a Free parse count as used/quota.
        const when = r.resetsAt ? new Date(r.resetsAt) : null;
        throw new Error(when && !isNaN(when.getTime())
          ? "your Kiwiply AI is used up for now — it resets on " + when.toLocaleDateString(undefined, { month: "long", day: "numeric", timeZone: "UTC" })
          : "monthly AI limit reached (" + r.used + "/" + r.quota + ")");
      }
      throw new Error("AI parsing unavailable");
    }
    const p = r.parsed;
    return scrubStructured({
      summary: p.summary || "",
      skills: Array.isArray(p.skills) ? p.skills : [],
      experience: Array.isArray(p.experience) ? p.experience : [],
      education: Array.isArray(p.education) ? p.education : [],
      languages: Array.isArray(p.languages) ? p.languages : [],
      projects: Array.isArray(p.projects) ? p.projects : [],
    });
  }

  async function parse(file, settings) {
    const rawText = await extractText(file);
    const aiRequested = Boolean(
      settings &&
      ((settings.llmEnabled && settings.apiKey) ||
        (settings.serverAiEnabled && settings.serverAiConsent && settings.apiBaseUrl && JAF.sync && JAF.tracking)),
    );
    const text = redactText(rawText, aiRequested);
    let structured;
    if (settings && settings.llmEnabled && settings.apiKey) {
      // 1. Bring-your-own key → direct LLM call (explicit user choice; takes priority).
      try { structured = await llmStructure(text, settings.apiKey); }
      catch { structured = heuristicStructure(text); structured.__warning = "LLM parse failed; used local parsing instead."; }
    } else if (settings && settings.serverAiEnabled && settings.serverAiConsent && settings.apiBaseUrl && JAF.sync && JAF.tracking) {
      // 2. Dossier server-side AI (opt-in + consent + connected) — heuristic on failure.
      try { structured = await serverStructure(text, settings); }
      catch { structured = heuristicStructure(text); structured.__warning = "AI parse failed; used local parsing instead."; }
    } else {
      // 3. Fully local heuristic parse.
      structured = heuristicStructure(text);
    }
    if (JAF.sensitive && typeof JAF.sensitive.redact === "function") structured = scrubStructured(structured);
    structured.__rawText = text;
    return structured;
  }

  JAF.parser = { parse, extractText, heuristicStructure, parseBio };
})();
