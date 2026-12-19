/* parser-core.js — pure resume text→structure logic, SHARED by the extension and
 * the web app. This is the structuring half of the old parser.js: heuristicStructure
 * (no-API parsing) + parseBio + all the regex helpers. It has ZERO dependency on the
 * DOM, chrome.*, window, pdf.js, or mammoth — it only turns plain text into objects.
 *
 * No build step: this loads as a classic <script> (attaches to JAF.parserCore) in the
 * extension AND as a CommonJS module (require) in Node and the Next.js web app, which
 * does its own file→text extraction and then calls the same heuristicStructure here.
 * The extension's parser.js keeps the environment-coupled I/O (PDF/DOCX/LLM) and
 * delegates structuring to this module.
 */
(function (root, factory) {
  "use strict";
  const api = factory();
  // Browser / extension global (and the jsdom test harness): attach to JAF.
  if (typeof root !== "undefined" && root) {
    const JAF = (root.JAF = root.JAF || {});
    JAF.parserCore = api;
  }
  // Node / bundler (web app, unit tests): CommonJS export.
  if (typeof module !== "undefined" && module.exports) module.exports = api;
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  "use strict";

  // Self-sufficient skills splitter — kept identical to JAF.schema.splitSkills so
  // standalone (web-app/Node) parsing matches the extension exactly. Splits on commas,
  // semicolons, pipes, bullets, " / ", " & ", " and ", and newlines/tabs; trims
  // bullets, drops over-long blobs, and dedupes case-insensitively.
  function splitSkills(input) {
    const arr = Array.isArray(input) ? input : [input];
    const SEP = /[,;\n\r\t|·•‣▪◦●○∙⁃•·]|\s\/\s|\s&\s|\sand\s/i;
    const out = [], seen = new Set();
    arr.forEach((chunk) => {
      String(chunk == null ? "" : chunk).split(SEP).forEach((raw) => {
        const v = raw.replace(/^[\s\-–—•*▪◦‣·●○∙⁃]+/, "").replace(/[\s:]+$/, "").trim();
        if (!v || v.length > 40) return;
        const key = v.toLowerCase();
        if (!seen.has(key)) { seen.add(key); out.push(v); }
      });
    });
    return out;
  }
  // Prefer the extension's schema.splitSkills when present (single source of truth in
  // that context — identical behavior); otherwise use the bundled one above.
  function resolveSplitSkills() {
    const g = typeof globalThis !== "undefined" ? globalThis : {};
    if (g.JAF && g.JAF.schema && g.JAF.schema.splitSkills) return g.JAF.schema.splitSkills;
    return splitSkills;
  }

  // --- Heuristic structuring (no API key) ----------------------------------
  const SECTION_WORDS = {
    summary: ["summary", "professional summary", "profile", "objective", "about", "about me"],
    skills: ["skills", "technical skills", "core competencies", "technologies", "expertise", "tech stack", "proficiencies"],
    experience: ["experience", "work experience", "employment", "professional experience", "work history", "employment history", "professional background"],
    education: ["education", "academic background", "academics", "qualifications", "academic qualifications"],
    projects: ["projects", "personal projects", "side projects", "academic projects", "selected projects", "notable projects"],
    languages: ["languages", "language proficiency", "spoken languages"],
    certifications: ["certifications", "certification", "certificates", "licenses", "licenses & certifications", "licenses and certifications", "professional certifications"],
    // recognized but parked so they DON'T bleed into the section above them:
    other: ["awards", "honors", "publications", "patents", "volunteer", "volunteering", "activities", "leadership", "interests", "hobbies", "references", "courses", "coursework", "involvement", "extracurricular"],
  };
  function detectSection(line) {
    // A heading stands alone on its line: a row with a column gap ("Languages<TAB>Python,
    // SQL") is a table row, not the Languages heading.
    if (line.includes("\t")) return null;
    const t = line.trim().toLowerCase().replace(/[:_*]/g, "").trim();
    if (t.length > 45) return null;
    for (const [sec, words] of Object.entries(SECTION_WORDS)) {
      if (words.some((w) => t === w || t === w + "s")) return sec;
    }
    for (const [sec, words] of Object.entries(SECTION_WORDS)) {
      // "Languages Python, SQL, Go" is a list that starts with a section word, not a heading.
      if (words.some((w) => (t.startsWith(w + " ") || t.startsWith(w + " &") || t.startsWith(w + " and")) && !t.slice(w.length).includes(","))) return sec;
    }
    // Relaxed match for headings that carry leading qualifiers, e.g. "Relevant
    // Technical Skills", "Core Technical Skills", "Areas of Expertise" — any heading
    // that ENDS in a section keyword. Gated on the line looking like a heading so we
    // never reclassify body text that merely happens to end in "skills".
    if (looksLikeHeading(line)) {
      for (const [sec, words] of Object.entries(SECTION_WORDS)) {
        if (words.some((w) => t.endsWith(" " + w) || t.endsWith(" " + w + "s"))) return sec;
      }
    }
    return null;
  }
  // Letter-spaced all-caps headings come out of pdf.js split at a kerning gap:
  // "PROFESSIONAL E XPERIENCE", "PROJECTS & COMMUNIT Y". Rejoin a lone capital with the
  // capital word it touches. Only used when the result names a section, so a middle
  // initial in a name ("JOHN A SMITH") is never glued on.
  function collapseSpacedCaps(line) {
    const s = String(line || "").trim();
    if (!s || s.length > 45 || s !== s.toUpperCase() || !/[A-Z]/.test(s)) return s;
    return s.replace(/\b([A-Z]) (?=[A-Z]{2,}\b)/g, "$1").replace(/\b([A-Z]{2,}) ([A-Z])\b/g, "$1$2");
  }
  // A short, capitalized line with no sentence punctuation — a section heading
  // rather than a bullet or a sentence. Used to safely relax keyword matching above.
  function looksLikeHeading(raw) {
    const s = String(raw || "").trim().replace(/[\s:*_]+$/g, "").trim();
    if (!s || s.length > 45) return false;
    if (BULLET_RE.test(raw)) return false;
    if (/[.!?,;]$/.test(s)) return false;
    const words = s.split(/\s+/);
    if (words.length < 2 || words.length > 6) return false; // single-word headings already caught above
    const sig = words.filter((w) => !/^(of|the|and|&|a|to|in|for|with)$/i.test(w));
    const allCaps = /[A-Za-z]/.test(s) && s === s.toUpperCase();
    const titleCase = sig.length > 0 && sig.every((w) => /^[^A-Za-z]*[A-Z]/.test(w));
    return allCaps || titleCase;
  }
  // Which section does the text BEFORE a colon name? (for inline "Label: a, b, c")
  function detectSectionWord(head) {
    const t = head.toLowerCase().replace(/[*_]/g, "").trim();
    if (!t || t.length > 30) return null;
    for (const [sec, words] of Object.entries(SECTION_WORDS)) {
      if (words.some((w) => t === w || t === w + "s" || t.startsWith(w))) return sec;
    }
    return null;
  }

  const MONTH = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?";
  const DATE_TOKEN = new RegExp(`(?:${MONTH}\\s*)?\\d{4}|\\d{1,2}\\/\\d{4}|\\d{1,2}\\/\\d{2}`, "i");
  const DATE_RE = new RegExp(`${DATE_TOKEN.source}|present|current|ongoing`, "i");
  const LOC_RE = /\bremote\b|\bhybrid\b|\bonsite\b|,\s*[A-Z]{2}\b|[A-Z][a-z]+,\s*[A-Z]{2}\b|,\s*[A-Z][a-z]+(?:\s[A-Z][a-z]+)*\s*$/;
  const TITLE_RE = /\b(engineer|developer|manager|intern|analyst|designer|scientist|consultant|lead|director|architect|administrator|specialist|coordinator|associate|officer|president|founder|owner|assistant|technician|researcher|programmer|strategist|recruiter|accountant|attorney|nurse|teacher|professor|fellow|ambassador|representative|agent|advisor|adviser|trainee|apprentice|head|vp|chief|cto|ceo|cfo|coo)\b/i;
  const BULLET_RE = /^\s*(?:[-–—•*▪◦‣·●○▸►▹◆◇∙⁃・]\s*|\d{1,2}[.)]\s+)/;
  const STRIP_BULLET = /^\s*(?:[-–—•*▪◦‣·●○▸►▹◆◇∙⁃・]\s*|\d{1,2}[.)]\s+)/;
  const DEGREE_RE = /\b(b\.?s\.?c?\.?|m\.?s\.?c?\.?|b\.?a\.?|m\.?a\.?|b\.?eng|m\.?eng|b\.?tech|m\.?tech|mba|ph\.?\s?d|bachelor|master|doctor(?:ate)?|associate|diploma|undergraduate|graduate)\b/i;

  // "City, ST" detection — a real US state abbreviation after a comma. Used to keep
  // a location (e.g. "Atlanta, GA") from ever being routed into skills/projects.
  const US_STATE_NAMES = { AL:"Alabama", AK:"Alaska", AZ:"Arizona", AR:"Arkansas", CA:"California", CO:"Colorado", CT:"Connecticut", DE:"Delaware", FL:"Florida", GA:"Georgia", HI:"Hawaii", ID:"Idaho", IL:"Illinois", IN:"Indiana", IA:"Iowa", KS:"Kansas", KY:"Kentucky", LA:"Louisiana", ME:"Maine", MD:"Maryland", MA:"Massachusetts", MI:"Michigan", MN:"Minnesota", MS:"Mississippi", MO:"Missouri", MT:"Montana", NE:"Nebraska", NV:"Nevada", NH:"New Hampshire", NJ:"New Jersey", NM:"New Mexico", NY:"New York", NC:"North Carolina", ND:"North Dakota", OH:"Ohio", OK:"Oklahoma", OR:"Oregon", PA:"Pennsylvania", RI:"Rhode Island", SC:"South Carolina", SD:"South Dakota", TN:"Tennessee", TX:"Texas", UT:"Utah", VT:"Vermont", VA:"Virginia", WA:"Washington", WV:"West Virginia", WI:"Wisconsin", WY:"Wyoming", DC:"District of Columbia" };
  const US_STATE_ABBR = new Set(Object.keys(US_STATE_NAMES));
  const US_STATE_BY_NAME = {}; Object.values(US_STATE_NAMES).forEach((n) => { US_STATE_BY_NAME[n.toLowerCase()] = n; });
  function isCityState(s) {
    if (!s) return false;
    const t = String(s).trim();
    // "Atlanta, GA"  or  "Atlanta, Georgia" / "New York, New York"
    const m = t.match(/^([A-Za-z][A-Za-z.'\- ]+),\s*([A-Za-z][A-Za-z. ]+)$/);
    return !!(m && resolveStateName(m[2]));
  }
  // Resolve a region token after a city ("GA", "Georgia", "New York", "GA 30301")
  // to its proper full state name, or null if it isn't a US state.
  function resolveStateName(region) {
    if (!region) return null;
    const r = String(region).trim().replace(/\s+\d.*$/, "").trim(); // drop a trailing zip etc.
    if (/^[A-Za-z]{2}$/.test(r) && US_STATE_ABBR.has(r.toUpperCase())) return US_STATE_NAMES[r.toUpperCase()];
    if (US_STATE_BY_NAME[r.toLowerCase()]) return US_STATE_BY_NAME[r.toLowerCase()];
    // tolerate trailing words ("Georgia Remote", "New York NY") by trying shorter prefixes
    const words = r.split(/\s+/);
    for (let n = Math.min(words.length, 3); n >= 1; n--) {
      const cand = words.slice(0, n).join(" ");
      if (US_STATE_BY_NAME[cand.toLowerCase()]) return US_STATE_BY_NAME[cand.toLowerCase()];
      if (/^[A-Za-z]{2}$/.test(cand) && US_STATE_ABBR.has(cand.toUpperCase())) return US_STATE_NAMES[cand.toUpperCase()];
    }
    return null;
  }

  function splitCells(line) {
    return line.split(/\t+|\s{2,}|\s*\|\s*|\s*•\s*|\s*·\s*|\s*‧\s*/).map((s) => s.trim()).filter(Boolean);
  }
  function cleanSeg(s) { return (s || "").replace(/^[\s,;:|\-–—]+|[\s,;:|\-–—]+$/g, "").trim(); }
  function parseDateRange(s) {
    const present = /present|current|ongoing|now/i.test(s);
    const tokens = s.match(new RegExp(DATE_TOKEN.source, "gi")) || [];
    const startDate = (tokens[0] || "").trim();
    const endDate = (tokens[1] || (present ? "Present" : "")).trim();
    return { startDate, endDate, current: present };
  }

  // Split a header line into segments on tabs / 2+ spaces / pipes / spaced dashes
  // (NOT commas — "City, ST" uses a comma).
  function splitSegs(line) {
    return line.split(/\t+|\s{2,}|\s*\|\s*|\s+[–—]\s+|\s+-\s+|\s*•\s*|\s*·\s*/).map((s) => s.trim()).filter(Boolean);
  }
  // "Meta, Atlanta, GA" -> ["Meta","Atlanta, GA"]; "Atlanta, GA" -> ["","Atlanta, GA"].
  // "Hyderabad, India" — a city plus a common country name also ends a header as its location.
  const COUNTRY = "(?:India|Canada|Mexico|Brazil|United Kingdom|UK|England|Ireland|Germany|France|Spain|Italy|Netherlands|Poland|Portugal|Sweden|Switzerland|Israel|UAE|United Arab Emirates|Singapore|Japan|China|Australia|New Zealand|Philippines|Pakistan|Bangladesh|Sri Lanka|Nigeria|Kenya|South Africa|USA|United States)";
  function splitCityState(tok) {
    const m = tok.match(new RegExp(`^(.*?)(?:,\\s*)?([A-Z][A-Za-z.'\\- ]+,\\s*(?:[A-Z]{2}|${COUNTRY})|remote|hybrid|onsite)\\s*$`, "i"));
    if (m) return [cleanSeg(m[1]), m[2].trim()];
    return [tok, null];
  }
  const RANGE_RE = new RegExp(`(?:${DATE_TOKEN.source}|present|current)\\s*(?:[-–—]|to|until|–|—)\\s*(?:${DATE_TOKEN.source}|present|current|ongoing)`, "i");
  const SINGLE_DATE_RE = new RegExp(`${DATE_TOKEN.source}|present|current|ongoing`, "i");

  function buildExpEntry(headerLines, bullets) {
    let company = "", title = "", location = "", startDate = "", endDate = "", current = false, dateFound = false;
    const candidates = [];
    for (const raw of headerLines) {
      let work = raw;
      // Pull the date RANGE (or single date) out first so it isn't split apart.
      const rm = work.match(RANGE_RE);
      if (rm && !dateFound) {
        const dr = parseDateRange(rm[0]); startDate = dr.startDate; endDate = dr.endDate; current = dr.current; dateFound = true;
        work = work.replace(rm[0], "  ");
      } else if (!dateFound) {
        const sm = work.match(SINGLE_DATE_RE);
        if (sm) { const dr = parseDateRange(work); startDate = dr.startDate; endDate = dr.endDate; current = dr.current; dateFound = true; work = work.replace(sm[0], "  "); }
      }
      // A date pulled from inside brackets leaves an empty "( )" / "[ ]" behind
      // (e.g. "Engineer, Google (2021 - Present)"). Drop it so the bracket doesn't
      // become a phantom company/title segment.
      work = work.replace(/[([{]\s*[)\]}]/g, " ");
      for (const seg of splitSegs(work)) {
        const [comp, loc] = splitCityState(seg);
        if (loc && !location) location = loc;
        if (comp) candidates.push(comp);
      }
    }
    // Classify: location, then title (by keyword), then company gets the rest. A segment
    // that carries a job-title keyword is never a location — guards against LOC_RE's loose
    // ", Propername" branch eating "Software Engineer, Google" when no real location exists.
    for (const c of candidates) { if (!location && LOC_RE.test(c) && !TITLE_RE.test(c)) { location = c; } }
    for (const c of candidates) { if (!title && c !== location && TITLE_RE.test(c)) { title = c; break; } }
    for (const c of candidates) {
      if (c === title || c === location) continue;
      if (!company) { company = c; continue; }
      if (!title) { title = c; }
    }
    // "Title at Company" / "Title @ Company" collapsed into one token.
    if (title && !company) {
      const at = title.match(/^(.*?)\s+(?:at|@)\s+(.+)$/i);
      if (at) { title = cleanSeg(at[1]); company = cleanSeg(at[2]); }
    }
    if (company && !title) {
      const at = company.match(/^(.*?)\s+(?:at|@)\s+(.+)$/i);
      if (at && TITLE_RE.test(at[1])) { title = cleanSeg(at[1]); company = cleanSeg(at[2]); }
    }
    if (!title && company && TITLE_RE.test(company)) { title = company; company = ""; }
    // "Software Engineer Intern, Stripe" → title + company (location already removed).
    if (title && !company && title.includes(",")) {
      const parts = title.split(/,\s*/);
      if (parts.length === 2 && !LOC_RE.test(parts[1]) && !/^[A-Z]{2}$/.test(parts[1].trim())) {
        if (TITLE_RE.test(parts[0]) && !TITLE_RE.test(parts[1])) { title = cleanSeg(parts[0]); company = cleanSeg(parts[1]); }
        else if (TITLE_RE.test(parts[1]) && !TITLE_RE.test(parts[0])) { company = cleanSeg(parts[0]); title = cleanSeg(parts[1]); }
      }
    }
    return { company: cleanSeg(company), title: cleanSeg(title), location: cleanSeg(location), startDate, endDate, current, bullets };
  }

  function parseExperience(lines) {
    const entries = [];
    let header = [], bullets = [], open = false, headerHasDate = false;
    const flush = () => {
      if (open && (header.length || bullets.length)) entries.push(buildExpEntry(header, bullets));
      header = []; bullets = []; open = false; headerHasDate = false;
    };
    // After bullets have started, a date-less non-bullet line is ambiguous: it's either
    // the next entry's header (its date is on a following line) or a wrapped bullet. Peek
    // ahead — a date within the next few non-bullet lines means a new entry starts here.
    const startsNewEntry = (idx) => {
      for (let j = idx + 1; j < lines.length && j <= idx + 3; j++) {
        if (BULLET_RE.test(lines[j])) return false;  // bullets follow → it was a wrapped bullet
        if (DATE_RE.test(lines[j])) return true;      // a date shortly after → a real header
      }
      return false;
    };
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i];
      const isBullet = BULLET_RE.test(line);
      const hasDate = DATE_RE.test(line);
      if (isBullet) { if (open) bullets.push(line.replace(STRIP_BULLET, "").trim()); continue; }
      if (!open) { open = true; header.push(line); if (hasDate) headerHasDate = true; continue; }
      if (hasDate) {
        // A date when the current entry already has its date (or already has bullets) is
        // the NEXT entry starting; otherwise it's THIS header's date, arriving on its own
        // line — attach it instead of prematurely splitting the entry.
        if (headerHasDate || bullets.length > 0) { flush(); open = true; header.push(line); headerHasDate = true; }
        else { header.push(line); headerHasDate = true; }
        continue;
      }
      if (bullets.length === 0 && header.length < 3) header.push(line); // still the header
      else if (startsNewEntry(i)) { flush(); open = true; header.push(line); }
      else bullets.push(line);
    }
    flush();
    return entries.filter((e) => e.company || e.title || e.bullets.length);
  }

  const DATE_PHRASE = new RegExp(`(?:${MONTH}\\s*)?(?:19|20)\\d{2}`, "i");
  // Pull graduation/attendance dates out of an education line and clean the residue.
  function extractEduDates(line) {
    const present = /present|current|expected|anticipat|ongoing/i.test(line);
    const phrases = line.match(new RegExp(DATE_PHRASE.source, "gi")) || [];
    let startDate = "", endDate = "";
    if (phrases.length >= 2) { startDate = phrases[0].trim(); endDate = phrases[1].trim(); }
    else if (phrases.length === 1) { endDate = phrases[0].trim(); } // a lone date = graduation/end
    if (present && !endDate) endDate = "Present";
    let cleaned = line;
    phrases.forEach((p) => { cleaned = cleaned.replace(p, "  "); });
    cleaned = cleaned
      .replace(/\b(expected graduation|expected|anticipated graduation|anticipated|graduation date|graduation|grad date|class of|graduating)\b/gi, "  ")
      .replace(/[([{]\s*[)\]}]/g, " ")
      .replace(/\s*[-–—|:]\s*(?=\s|$)/g, " ")
      .replace(/\s{2,}/g, "  ").trim();
    return { startDate, endDate, cleaned };
  }

  function parseEducation(lines) {
    const out = [];
    let ed = null;
    const isSchool = (l) => /university|college|institute|\bschool\b|academy|polytechnic|seminary/i.test(l);
    const startNew = (line) => {
      const { startDate, endDate, cleaned } = extractEduDates(line);
      let location = "", school = "", degree = "", field = "";
      const segs = [];
      for (const seg of splitSegs(cleaned)) {
        // "M.S. Computer Science, The University of Texas at Dallas": degree and school in one
        // segment, split at the first comma part that names a school.
        const parts = seg.split(/,\s+/);
        const k = parts.findIndex(isSchool);
        if (k > 0 && DEGREE_RE.test(parts.slice(0, k).join(", "))) segs.push(parts.slice(0, k).join(", "), parts.slice(k).join(", "));
        else segs.push(seg);
      }
      for (const seg of segs) {
        const [rest, loc] = splitCityState(seg);
        if (loc && !location) location = loc;
        const core = rest || seg;
        if (!school && isSchool(core)) school = core;
        else if (!degree && DEGREE_RE.test(core)) {
          degree = (core.match(DEGREE_RE) || [""])[0];
          const rest = core.replace(DEGREE_RE, "").replace(/\bgpa\b.*$/i, "").replace(/^[\s,.\-–—]+/, "");
          const inField = rest.match(/\bin\s+([A-Z][A-Za-z &]+)/);
          field = cleanSeg(inField ? inField[1] : /^[A-Z]/.test(rest) ? rest : "");
        }
      }
      if (!school) school = cleanSeg(segs.find(isSchool) || segs[0] || cleaned);
      return {
        school: cleanSeg(school), degree, field, startDate, endDate,
        gpa: (line.match(/gpa[:\s]*([0-4]\.\d{1,2})/i) || [, ""])[1] || "",
        location: cleanSeg(location),
      };
    };
    for (const line of lines) {
      if (BULLET_RE.test(line) && ed) continue;
      if (isSchool(line) || (!ed && DEGREE_RE.test(line))) {
        if (ed) out.push(ed);
        ed = startNew(line);
      } else if (ed) {
        if (!ed.degree && DEGREE_RE.test(line)) ed.degree = (line.match(DEGREE_RE) || [""])[0];
        if (!ed.field) {
          const inField = line.match(/(?:in|of|major(?:ing)?\s+in)\s+([A-Z][A-Za-z &]+)/);
          if (inField) ed.field = cleanSeg(inField[1]);
          else if (DEGREE_RE.test(line)) {
            const after = line.replace(DEGREE_RE, "").replace(/^[\s,.\-–—]+/, "");
            const f = after.match(/^([A-Z][A-Za-z &]{2,})/);
            if (f) ed.field = cleanSeg(f[1].split(/,/)[0]);
          }
        }
        if (!ed.gpa) { const g = line.match(/gpa[:\s]*([0-4]\.\d{1,2})/i); if (g) ed.gpa = g[1]; }
        const d = extractEduDates(line);
        if (d.startDate && !ed.startDate) ed.startDate = d.startDate;
        if (d.endDate && !ed.endDate) ed.endDate = d.endDate;
        if (!ed.location) { const [, loc] = splitCityState(line); if (loc) ed.location = loc; }
      }
    }
    if (ed) out.push(ed);
    return out.filter((e) => e.school);
  }

  // One certification per line; a wrapped line (no bullet, starts lower-case) joins the one above.
  function parseCertifications(lines) {
    const out = [];
    for (const raw of lines) {
      const isBullet = BULLET_RE.test(raw);
      const t = raw.replace(STRIP_BULLET, "").trim();
      if (!t) continue;
      if (!isBullet && out.length && /^[a-z(]/.test(t)) out[out.length - 1] += " " + t;
      else out.push(t);
    }
    return out.filter((c) => c.length <= 160);
  }

  // "AWS (EKS, EC2, S3)" -> "AWS, EKS, EC2, S3": a parenthesised list inside a skills row is
  // more skills, not one skill split at its commas ("AWS (EKS", "S3)").
  function expandParenList(s) {
    return String(s || "").replace(/([^,()]+?)\s*\(([^()]*,[^()]*)\)/g, "$1, $2");
  }

  function parseLanguages(lines) {
    const PROF = /native|fluent|professional|conversational|basic|intermediate|advanced|proficient|beginner|elementary|working|bilingual|mother\s*tongue/i;
    const out = [];
    for (const raw of lines) {
      for (const part of raw.split(/[,;]| and /i).map((s) => s.trim()).filter(Boolean)) {
        const paren = part.match(/^([A-Za-z][A-Za-z\s]+?)\s*\(([^)]+)\)/);
        const dash = part.match(/^([A-Za-z][A-Za-z\s]+?)\s*[:\-–—]\s*(.+)$/);
        if (paren) out.push({ name: paren[1].trim(), proficiency: paren[2].trim() });
        else if (dash && PROF.test(dash[2])) out.push({ name: dash[1].trim(), proficiency: dash[2].trim() });
        else if (/^[A-Za-z][A-Za-z\s]{1,18}$/.test(part)) out.push({ name: part.trim(), proficiency: "" });
      }
    }
    return out.filter((l) => l.name && l.name.length <= 24);
  }

  // A skills-section category label (often appears bare or as "Category: a, b, c").
  const CATEGORY_RE = /^(?:programming\s+|developer\s+|technical\s+)?(?:languages?|frameworks?|libraries|tools?|technolog(?:y|ies)|databases?|cloud|devops|platforms?|methodolog(?:y|ies)|concepts?|paradigms?|operating\s+systems?|os|version\s+control|testing|data|machine\s+learning|ml|ai|soft\s+skills?|frontend|front-end|backend|back-end|design|other|misc(?:ellaneous)?|certifications?|skills?|competencies|expertise|proficiencies|stack)\b/i;
  function skillsFromName(n) {
    let s = n; const cm = n.match(CATEGORY_RE);
    if (cm) s = n.replace(CATEGORY_RE, "").replace(/^[\s:–—\-|]+/, "");
    return s.split(/[,•·\/|]/).map((x) => x.trim()).filter((x) => x && x.length <= 30);
  }
  // Is this "project" actually a skills line/category that slipped into the section?
  function looksLikeSkillsProject(p) {
    if (p.bullets && p.bullets.length) return false;       // real projects have descriptions
    const n = (p.name || "").trim(); if (!n) return true;
    const toks = n.split(/[,•·\/|]/).map((s) => s.trim()).filter(Boolean);
    if (toks.length >= 2 && toks.every((t) => t.length <= 25 && (t.match(/\s/g) || []).length <= 1)) return true; // a tech list
    const cm = n.match(CATEGORY_RE);
    if (cm) {
      const rest = n.replace(CATEGORY_RE, "").replace(/^[\s:–—\-|]+/, "").trim();
      if (!rest) return true;                               // bare category header
      if (/[,•·\/|]/.test(rest)) {
        const rtoks = rest.split(/[,•·\/|]/).map((s) => s.trim()).filter(Boolean);
        if (rtoks.length >= 2 && rtoks.every((t) => t.length <= 25 && (t.match(/\s/g) || []).length <= 1)) return true;
      }
    }
    return false;
  }

  // True when a line is ENTIRELY skills-category words + connectors (e.g. "Frameworks
  // & Libraries", "Cloud / DevOps", "Languages") — a sub-heading, not a skill itself.
  function isPureCategoryLabel(line) {
    if (line.includes(":")) return false;
    let s = " " + line.toLowerCase() + " ";
    s = s.replace(/[,&\/\-–—|+]/g, " ");
    s = s.replace(/\b(programming|developer|technical|languages?|frameworks?|libraries|tools?|technolog(?:y|ies)|databases?|cloud|devops|platforms?|methodolog(?:y|ies)|concepts?|paradigms?|operating|systems?|os|version|control|testing|machine|learning|ml|ai|soft|skills?|competencies|expertise|proficiencies|stack|and|other|misc(?:ellaneous)?|certifications?|frontend|backend|design|data)\b/g, " ");
    return s.replace(/\s+/g, "").length === 0;
  }

  function parseProjects(lines) {
    const out = [];
    let pj = null;
    const skills = [];
    const techLine = /^(technolog(?:y|ies)|tech stack|tech|tools?|stack|built with|skills?\s*used|frameworks?|libraries|languages?)\s*[:\-–—]/i;
    const addSkills = (str) => str.split(/[,•·\/|]|\sand\s/i).map((s) => s.trim()).filter((s) => s && s.length <= 40).forEach((s) => skills.push(s));
    const looksLikeTechList = (line) => {
      if (/[()]/.test(line)) return false; // parens handled separately
      if (isCityState(line)) return false; // "Atlanta, GA" is a location, not a tech list
      const toks = line.split(/[,•·\/|]/).map((s) => s.trim()).filter(Boolean);
      if (toks.length < 2) return false;
      return toks.every((t) => t.length <= 25 && (t.match(/\s/g) || []).length <= 1 && !/[.!?]$/.test(t) && !/\b(the|and|with|using|built|develop|created?|designed?|implement|led|managed|improv|increas|reduc|responsible)\b/i.test(t));
    };
    for (const line of lines) {
      if (BULLET_RE.test(line)) {
        const b = line.replace(STRIP_BULLET, "").trim();
        if (pj) { pj.bullets.push(b); continue; }
        // A bulleted list with no project headings: each bullet is its own project,
        // "name: description" when it reads that way.
        const nm = b.match(/^([^:]{2,70}):\s+(.+)$/);
        if (b) out.push(nm ? { name: cleanSeg(nm[1]), bullets: [nm[2].trim()] } : { name: b, bullets: [] });
        continue;
      }
      if (isCityState(line)) continue; // stray "City, ST" line — not a project nor a skill
      const tm = line.match(techLine);
      if (tm) { addSkills(line.slice(tm[0].length)); continue; }   // labeled tech list -> skills
      // Pull a trailing "(React, Node, Postgres)" off a project name into skills first.
      let work = line, parenTech = null;
      const paren = work.match(/\(([^)]+)\)\s*$/);
      if (paren && looksLikeTechList(paren[1])) { parenTech = paren[1]; work = work.replace(/\s*\([^)]*\)\s*$/, ""); }
      if (!parenTech && looksLikeTechList(work)) { addSkills(work); continue; } // bare tech list -> skills, not a project
      if (pj) out.push(pj);
      if (parenTech) addSkills(parenTech);
      // Also lift a trailing "| React, Node" / "— Python, Flask" off the name.
      const segs = work.split(/\s*\|\s*|\s+[–—]\s+|\s+-\s+/);
      const name = cleanSeg(segs[0] || work);
      if (segs.length > 1) {
        const tail = segs.slice(1).join(", ");
        if (!isCityState(tail)) { // don't lift a trailing "City, ST" location into skills
          const toks = tail.split(/[,•·\/]/).map((s) => s.trim()).filter(Boolean);
          if (toks.length && toks.every((t) => t.length <= 28 && (t.match(/\s/g) || []).length <= 1)) toks.forEach((t) => skills.push(t));
        }
      }
      pj = { name, bullets: [] };
    }
    if (pj) out.push(pj);
    return { projects: out.filter((p) => p.name), skills };
  }

  function heuristicStructure(text) {
    const splitFn = resolveSplitSkills();
    const lines = text.split("\n").map((l) => l.replace(/ /g, " ").replace(/\s+$/g, "")).map((l) => l.trim()).filter(Boolean);
    const sections = { summary: [], skills: [], experience: [], education: [], projects: [], languages: [], certifications: [], other: [] };
    const skillGroups = [];
    let cur = "other";
    const profRe = /native|fluent|conversational|intermediate|advanced|beginner|proficient|basic|bilingual|elementary|working|mother\s*tongue/i;
    for (let li = 0; li < lines.length; li++) {
      let line = lines[li];
      const collapsed = collapseSpacedCaps(line);
      if (collapsed !== line && detectSection(collapsed)) line = collapsed;
      // Inline "Label: a, b, c", or a two-column table row "Label<TAB>a, b, c".
      // A tab row is "label | list" only when the right cell is a list and the left one isn't
      // ("Python<TAB>Java<TAB>SQL" is just a tabbed skills list).
      const tab = line.indexOf("\t");
      const tabLabel = tab > 0 && tab < 40 && !line.slice(0, tab).includes(",") && line.slice(tab + 1).includes(",");
      const colon = tabLabel ? tab : line.indexOf(":");
      if (colon > 0 && colon < (tabLabel ? 40 : 30)) {
        const head = line.slice(0, colon).trim();
        const content = line.slice(colon + 1).trim();
        if (cur === "skills") {
          if (isCityState(content)) continue;                            // "Location: Atlanta, GA" — not a skill
          if (content) {                                                 // skill sub-category
            sections.skills.push(content);
            skillGroups.push({ name: head, skills: content });
            continue;
          }
          // "Data:" with nothing after it — a dangling category label; drop it (its
          // skills follow on later lines and stay, since cur is still "skills").
          if (isPureCategoryLabel(head) || CATEGORY_RE.test(head.trim())) continue;
        } else if (content) {
          const isec = detectSectionWord(head);
          if (isec && isec !== "other" && sections[isec]) { sections[isec].push(content); continue; }
        }
      }
      const sec = detectSection(line);
      // Drop a bare skills sub-heading (and keep its skills, which follow) instead of
      // letting it leak in as a literal skill.
      if (cur === "skills" && sec !== "certifications" && !line.includes(":") && line.length <= 40 && isPureCategoryLabel(line)) continue;
      // Drop a stray "City, ST" line sitting in the skills section (contact/location residue).
      if (cur === "skills" && isCityState(line)) continue;
      if (sec) {
        // A category word that is also a section name ("Languages", "Technologies")
        // followed by a tech list (not proficiency text) is a skills sub-heading, not
        // a real spoken-languages/other section — don't switch on it.
        // A real certifications heading is its own section, never a skills sub-heading.
        if (sec !== "certifications" && isPureCategoryLabel(line) && line.length <= 22 && !profRe.test(lines[li + 1] || "")) {
          if (cur === "skills" || cur === "projects") continue;
          cur = "skills"; continue;
        }
        cur = sec; continue;
      }
      sections[cur].push(line);
    }
    // Route skills through the shared splitter so multi-skill blobs become separate
    // skills (handles ; | tabs / & "and" beyond the legacy comma/bullet split).
    const skills = (splitFn(sections.skills.map(expandParenList)))
      .join(", ")
      .split(/[,•|·•\n]|\s•\s|\s\/\s/)
      .map((s) => s.replace(/^[-–•\s]+/, "").trim())
      .filter((s) => s && s.length <= 40);

    const projResult = parseProjects(sections.projects);
    // Technical skills found inside the projects section belong in skills.
    for (const s of projResult.skills) {
      if (!skills.some((x) => x.toLowerCase() === s.toLowerCase())) skills.push(s);
    }
    // A "project" that is really a skills category or a tech list → move it to skills.
    const realProjects = [];
    for (const p of projResult.projects) {
      if (looksLikeSkillsProject(p)) {
        for (const s of skillsFromName(p.name)) if (!skills.some((x) => x.toLowerCase() === s.toLowerCase())) skills.push(s);
      } else realProjects.push(p);
    }

    return {
      summary: sections.summary.join(" ").trim(),
      skills,
      skillGroups: skillGroups.map((g) => ({ name: g.name, skills: splitFn(expandParenList(g.skills)) })).filter((g) => g.skills.length),
      certifications: parseCertifications(sections.certifications),
      experience: parseExperience(sections.experience),
      education: parseEducation(sections.education),
      languages: parseLanguages(sections.languages),
      projects: realProjects,
    };
  }

  // --- Bio extraction (name / contact / links) -----------------------------
  // Pull personal-profile fields out of the resume header so the options page can
  // offer to populate the single shared Bio. Returns only the fields it is
  // reasonably confident about; everything else is left for the user to fill.
  function parseBio(text) {
    const bio = {};
    const lines = (text || "").split("\n").map((l) => l.replace(/ /g, " ").trim()).filter(Boolean);
    const head = lines.slice(0, 15).join("\n").replace(/ /g, " ");

    const email = (text.match(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/) || [])[0];
    if (email) bio.email = email.trim();

    const phone = (text.match(/(?:\+?\d{1,3}[-.\s]?)?\(?\d{3}\)?[-.\s]?\d{3}[-.\s]?\d{4}\b/) || [])[0];
    if (phone) bio.phone = phone.trim();

    const li = (text.match(/(?:https?:\/\/)?(?:www\.)?linkedin\.com\/[^\s)|,]+/i) || [])[0];
    if (li) bio.linkedin = /^https?:/i.test(li) ? li : "https://" + li;
    const gh = (text.match(/(?:https?:\/\/)?(?:www\.)?github\.com\/[^\s)|,]+/i) || [])[0];
    if (gh) bio.github = /^https?:/i.test(gh) ? gh : "https://" + gh;
    const urls = text.match(/https?:\/\/[^\s)|,]+/gi) || [];
    const site = urls.find((u) => !/linkedin\.com|github\.com/i.test(u));
    if (site) bio.website = site;

    // "City, ST" / "City, Full State Name" in the header block. The state is stored
    // as its proper full name so it matches the Bio state dropdown.
    for (const l of head.split("\n")) {
      const m = l.match(/([A-Z][A-Za-z.'\- ]+?),\s*([A-Za-z][A-Za-z. ]+)/);
      if (!m) continue;
      const full = resolveStateName(m[2]);
      if (full) { bio.city = cleanSeg(m[1]); bio.state = full; break; }
    }

    // Name: first plausible "First Last" line near the top — no digits/@, not a
    // section heading, not a job title.
    for (const l of lines.slice(0, 6)) {
      if (/[@\d]/.test(l) || detectSection(l) || TITLE_RE.test(l)) continue;
      const words = l.split(/\s+/).filter(Boolean);
      if (words.length >= 2 && words.length <= 4 && words.every((w) => /^[A-Za-z][A-Za-z.'\-]*$/.test(w))) {
        bio.firstName = words[0];
        bio.lastName = words.slice(1).join(" ");
        break;
      }
    }
    return bio;
  }

  // DOCX headers and footers are separate XML parts, not part of word/document.xml. Extract the
  // visible Word text from one part without pulling a DOM or ZIP dependency into
  // this shared, pure module. The caller is responsible for opening the DOCX ZIP.
  function extractWordXmlText(xml) {
    const source = String(xml == null ? "" : xml);
    if (!source) return "";
    const codePoint = (value) => {
      const n = parseInt(value, 16);
      return Number.isInteger(n) && n >= 0 && n <= 0x10FFFF ? String.fromCodePoint(n) : "";
    };
    const decode = (value) => String(value)
      .replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"')
      .replace(/&apos;/g, "'").replace(/&amp;/g, "&")
      .replace(/&#x([0-9a-f]+);/gi, (_, hex) => codePoint(hex))
      .replace(/&#(\d+);/g, (_, digits) => codePoint(parseInt(digits, 10).toString(16)));
    const lines = [], current = [];
    const tokens = /<w:\/?p(?:\s[^>]*)?\/?>|<w:t(?:\s[^>]*)?>([\s\S]*?)<\/w:t>|<w:tab(?:\s[^>]*)?\/?\s*>|<w:(?:br|cr)(?:\s[^>]*)?\/?\s*>/gi;
    const flush = () => {
      const line = current.join("").replace(/[ \r\n]+/g, " ").trim();
      if (line) lines.push(line);
      current.length = 0;
    };
    let match;
    while ((match = tokens.exec(source))) {
      const token = match[0];
      if (/^<w:\/p/i.test(token)) flush();
      else if (/^<w:p/i.test(token)) { if (current.length) flush(); }
      else if (match[1] !== undefined) current.push(decode(match[1]));
      else if (/w:tab/i.test(token)) current.push("\t");
      else current.push("\n");
    }
    flush();
    return lines.join("\n");
  }

  // Text boxes in the main document are nested below w:txbxContent and may be omitted by
  // the high-level DOCX reader. Only inspect those fragments so the caller can keep the
  // normal body extraction without duplicating every body paragraph.
  function extractWordTextBoxText(xml) {
    const source = String(xml == null ? "" : xml);
    if (!source) return "";
    const parts = [];
    const re = /<w:txbxContent(?:\s[^>]*)?>([\s\S]*?)<\/w:txbxContent>/gi;
    let match;
    while ((match = re.exec(source))) {
      const text = extractWordXmlText(match[1]);
      if (text && !parts.includes(text)) parts.push(text);
    }
    return parts.join("\n");
  }

  // --- PDF layout reconstruction (column-aware) ----------------------------
  // Turn positioned PDF text items into reading-order plain text. The naive approach
  // (group every item by its y row, left-to-right) shreds TWO-COLUMN resumes: a skills
  // sidebar and the experience column share rows, so they interleave into garbage. Here
  // we first detect a consistent vertical gutter; if found, each column is read fully
  // top-to-bottom (left, then right) before handing off to the text structurer. Single
  // column (the common case) falls through to the original y-ordering, unchanged.
  //
  // items: [{ x, y, w, str }] — x = left edge, y = baseline (PDF y grows upward),
  // w = advance width, str = text. Pure: no pdf.js/DOM dependency, so the web app and
  // the extension reconstruct identically.
  const ROW_TOL = 2;        // items within 2pt of a row's baseline share it (right-aligned dates sit ~0.8pt off)
  const GLYPH_RE = /^[-–—•*▪◦‣·●○▸►▹◆◇∙⁃・]$/;
  // Group items into rows, then join each row's items: a large x gap is a column break
  // (emitted as a TAB, which the structurer reads as a cell separator), a touching item
  // continues the word ("Computer Science" + ", The University"), anything else is a space.
  function buildRows(items) {
    const sorted = items.slice().sort((a, b) => b.y - a.y || a.x - b.x);
    const rows = [];
    for (const it of sorted) {
      const row = rows[rows.length - 1];
      if (row && Math.abs(row.y - it.y) <= ROW_TOL) row.items.push(it);
      else rows.push({ y: it.y, items: [it] });
    }
    const out = [];
    for (const row of rows) {
      const its = row.items.sort((a, b) => a.x - b.x);
      let text = "", prev = null, right = -Infinity;
      const cells = [];
      for (const it of its) {
        const str = it.str.replace(/\s+/g, " ");
        if (prev) {
          const hasW = typeof prev.w === "number" && prev.w > 0;
          const gap = hasW ? it.x - (prev.x + prev.w) : null;
          const charW = hasW ? prev.w / Math.max(1, prev.str.length) : 0;
          if (gap != null && gap > Math.max(12, 3 * charW) && !GLYPH_RE.test(prev.str.trim())) { text = text.trimEnd() + "\t"; cells.push(it.x); }
          else if (gap != null && gap < 0.8) { /* touching: same word/run */ }
          else text += " ";
        } else cells.push(it.x);
        text += str;
        prev = it;
        if (typeof it.w === "number") right = Math.max(right, it.x + it.w);
      }
      text = text.replace(/ {2,}/g, " ").replace(/ *\t */g, "\t").trim();
      if (!text) continue;
      const glyph = its.length > 1 && GLYPH_RE.test(its[0].str.trim());
      out.push({ y: row.y, x: its[0].x, contentX: glyph ? its[1].x : its[0].x, right: right === -Infinity ? its[0].x : right, cells, text, bullet: glyph || BULLET_RE.test(text) });
    }
    return out;
  }
  function itemsToText(items) {
    const rows = buildRows(items);
    if (!rows.length) return "";
    // Body margin: the left-most x that at least two lines start at.
    const xs = rows.map((r) => r.x);
    const sameX = (a, b) => Math.abs(a - b) <= 1;
    const shared = xs.filter((x) => xs.filter((o) => sameX(o, x)).length >= 2);
    const margin = Math.min(...(shared.length ? shared : xs));
    const maxRight = Math.max(...rows.map((r) => r.right));
    const full = (r) => r.right >= margin + 0.8 * (maxRight - margin);
    // A line wrapped out of the bullet above: that bullet filled the line, and it either
    // didn't end a sentence or this line starts lower-case.
    const wraps = (prev, r) => full(prev) && (!/[.!?]["')\]]?$/.test(prev.text) || /^[a-z]/.test(r.text));
    const out = [];
    let seenMargin = false;
    for (const r of rows) {
      const prev = out[out.length - 1];
      const indent = r.x - margin;
      if (prev && !r.bullet && r.cells.length === 1) {
        // Wrapped cell of a two-column table row ("…, incident" / "response, SLOs").
        if (prev.cells.length >= 2 && indent > 40 && sameX(r.x, prev.cells[prev.cells.length - 1]) && prev.y - r.y < 20) {
          prev.text += " " + r.text; prev.right = r.right; continue;
        }
        // Wrapped bullet text, aligned under the bullet's text.
        if (prev.bullet && indent >= 6 && Math.abs(r.x - prev.contentX) <= 2 && wraps(prev, r)) {
          prev.text += " " + r.text; prev.right = r.right; continue;
        }
        // Bullet dots drawn as shapes aren't text: an indented line (shared by other lines,
        // under a body-margin line) is a bullet.
        if (seenMargin && indent >= 6 && indent <= 40 && rows.filter((o) => sameX(o.x, r.x)).length >= 2) {
          r.text = "• " + r.text; r.bullet = true; r.contentX = r.x;
        }
      }
      if (sameX(r.x, margin)) seenMargin = true;
      out.push(r);
    }
    return out.map((r) => r.text).join("\n");
  }
  // Find an x where text splits into a left and a right column that BOTH run most of the
  // page height with very few rows crossing — the signature of a real two-column layout
  // (not just right-aligned dates, which only span a few rows). Returns the x, or null.
  function findColumnSplit(items) {
    let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
    for (const it of items) {
      const r = it.x + (it.w || 0);
      if (it.x < minX) minX = it.x;
      if (r > maxX) maxX = r;
      if (it.y < minY) minY = it.y;
      if (it.y > maxY) maxY = it.y;
    }
    const pageW = maxX - minX, pageH = maxY - minY;
    if (pageW <= 0 || pageH <= 0) return null;
    const NB = 16; // vertical bands used to measure how much height each side covers
    const bandOf = (y) => Math.min(NB - 1, Math.max(0, Math.floor(((maxY - y) / pageH) * NB)));
    let best = null;
    for (let frac = 0.28; frac <= 0.72 + 1e-9; frac += 0.02) {
      const g = minX + frac * pageW;
      const leftBands = new Set(), rightBands = new Set(), crossBands = new Set();
      let cross = 0;
      for (const it of items) {
        const l = it.x, r = it.x + (it.w || 0), b = bandOf(it.y);
        if (r <= g) leftBands.add(b);
        else if (l >= g) rightBands.add(b);
        else { crossBands.add(b); cross++; }
      }
      if (leftBands.size >= NB * 0.5 && rightBands.size >= NB * 0.5 && crossBands.size <= NB * 0.2) {
        const score = crossBands.size * 1000 + cross;
        if (!best || score < best.score) best = { g, score };
      }
    }
    return best ? best.g : null;
  }
  function reconstructPdfText(items) {
    const its = (items || []).filter((it) => it && typeof it.str === "string" && it.str.trim() !== "");
    if (its.length < 8) return itemsToText(its); // too little text to risk column detection
    const g = findColumnSplit(its);
    if (g == null) return itemsToText(its);
    const left = [], right = [];
    for (const it of its) (it.x + (it.w || 0) / 2 < g ? left : right).push(it);
    if (left.length < 3 || right.length < 3) return itemsToText(its); // not really two columns
    return itemsToText(left) + "\n" + itemsToText(right);
  }

  // --- LLM pre-processing ----------------------------------------------------
  // cleanForLlm(text): tidy extracted resume text before sending it to the
  // server-side LLM parser — fewer tokens, cleaner signal. Only lossless-ish
  // cleanups: ligature/typographic normalization, de-hyphenation of wrapped words,
  // page-number and repeated header/footer removal, whitespace collapse, length cap.
  const MAX_LLM_CHARS = 30000; // matches the server's cap; a resume is 1-3 pages
  function cleanForLlm(text) {
    let t = String(text == null ? "" : text);
    // Ligatures + typographic variants → plain equivalents (pdf.js often emits these).
    t = t
      .replace(/ﬀ/g, "ff").replace(/ﬁ/g, "fi").replace(/ﬂ/g, "fl")
      .replace(/ﬃ/g, "ffi").replace(/ﬄ/g, "ffl")
      .replace(/[‘’‛]/g, "'")
      .replace(/[“”‟]/g, '"')
      .replace(/\u00A0/g, " ")
      .replace(/[\u200B-\u200D\uFEFF\u00AD]/g, ""); // zero-widths + BOM + soft hyphen
    t = t.replace(/\r\n?/g, "\n");
    // De-hyphenate words wrapped across lines: "engin-\neering" → "engineering".
    t = t.replace(/([A-Za-z]{2,})-\n(?=[a-z])/g, "$1");
    const lines = t.split("\n").map((l) => l.replace(/[ \t]+$/g, ""));
    // Count exact occurrences so per-page repeats (headers/footers) can be deduped.
    const counts = new Map();
    for (const l of lines) {
      const k = l.trim();
      if (k) counts.set(k, (counts.get(k) || 0) + 1);
    }
    const seen = new Set();
    const out = [];
    for (const l of lines) {
      const k = l.trim();
      // Pure page markers add nothing: "3", "2/3", "Page 1 of 2", "- 4 -".
      if (/^(?:-\s*)?(?:page\s+)?\d{1,3}(?:\s*(?:of|\/)\s*\d{1,3})?(?:\s*-)?$/i.test(k)) continue;
      // A substantial line repeated 3+ times is a per-page header/footer — keep the first.
      if (k.length >= 12 && (counts.get(k) || 0) >= 3) {
        if (seen.has(k)) continue;
        seen.add(k);
      }
      out.push(l.replace(/[ \t]{3,}/g, "  ")); // collapse space runs; keep 2-space cell gaps
    }
    t = out.join("\n").replace(/\n{3,}/g, "\n\n").trim();
    return t.length > MAX_LLM_CHARS ? t.slice(0, MAX_LLM_CHARS) : t;
  }

  // looksGarbled(text): did text extraction fail badly enough that the ORIGINAL FILE
  // should be sent to the LLM instead (scanned PDF, CID-glyph soup, mojibake)?
  function looksGarbled(text) {
    const t = String(text == null ? "" : text);
    const nonSpace = t.replace(/\s+/g, "");
    if (nonSpace.length < 200) return true; // image-only/empty PDF
    const bad = (t.match(/�/g) || []).length;
    if (bad / nonSpace.length > 0.01) return true; // mojibake
    const letters = (nonSpace.match(/[A-Za-z]/g) || []).length;
    if (letters / nonSpace.length < 0.5) return true; // symbol soup (broken CID maps)
    const words = (t.match(/[A-Za-z]{3,}/g) || []).length;
    return words < 30; // too little real prose to be a resume
  }

  return { heuristicStructure, parseBio, splitSkills, extractWordXmlText, extractWordTextBoxText, reconstructPdfText, cleanForLlm, looksGarbled };
});
