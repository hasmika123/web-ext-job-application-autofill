/* A measured, synthetic parser contract set. This is field coverage of maintained fixtures,
 * not a claim about accuracy on unsupplied real-world resumes. */
const fs = require("fs");
const path = require("path");
const core = require(path.join("..", "src", "lib", "parser-core.js"));
const cases = JSON.parse(fs.readFileSync(path.join(__dirname, "fixtures", "parser-benchmark.json"), "utf8"));

let passed = 0;
let total = 0;
const failures = [];
function check(id, label, condition, actual) {
  total++;
  if (condition) passed++;
  else failures.push(`${id}: ${label} -> ${JSON.stringify(actual)}`);
}
function has(values, expected) {
  return values.some((v) => String(v).toLowerCase() === String(expected).toLowerCase());
}

for (const fixture of cases) {
  const parsed = core.heuristicStructure(fixture.text);
  const bio = core.parseBio(fixture.text);
  const e = fixture.expect;
  if (e.summaryContains) check(fixture.id, "summary", parsed.summary.toLowerCase().includes(e.summaryContains.toLowerCase()), parsed.summary);
  for (const skill of e.skills || []) check(fixture.id, `skill ${skill}`, has(parsed.skills, skill), parsed.skills);
  for (const expected of e.experience || []) {
    const actual = parsed.experience.find((row) => row.company === expected.company && row.title === expected.title) || {};
    check(fixture.id, `experience ${expected.company}/${expected.title}`, actual.company === expected.company && actual.title === expected.title, actual);
    if (expected.current !== undefined) check(fixture.id, `current ${expected.company}`, actual.current === expected.current, actual);
    if (expected.minBullets !== undefined) check(fixture.id, `bullets ${expected.company}`, actual.bullets.length >= expected.minBullets, actual.bullets);
  }
  if (e.educationSchoolContains) check(fixture.id, "education school", parsed.education.some((row) => row.school.toLowerCase().includes(e.educationSchoolContains.toLowerCase())), parsed.education);
  for (const language of e.languages || []) check(fixture.id, `language ${language}`, parsed.languages.some((row) => row.name.toLowerCase() === language.toLowerCase()), parsed.languages);
  if (e.project) check(fixture.id, "project", parsed.projects.some((row) => row.name === e.project), parsed.projects);
  if (e.certification) check(fixture.id, "certification", parsed.certifications.includes(e.certification), parsed.certifications);
  for (const [field, expected] of Object.entries(e.bio || {})) check(fixture.id, `bio ${field}`, bio[field] === expected, bio);
}

const coverage = total === 0 ? 0 : Math.round((passed / total) * 100);
console.log(`[parser-benchmark] ${passed}/${total} expectations passed (${coverage}% synthetic contract coverage; ${cases.length} fixtures)`);
if (failures.length) {
  failures.forEach((failure) => console.log("  x " + failure));
  process.exit(1);
}
if (coverage < 100) {
  console.error("[parser-benchmark] Coverage threshold is 100% for the maintained synthetic contract set.");
  process.exit(1);
}
console.log("[parser-benchmark] This result measures the scrubbed fixture contract only; it is not real-world accuracy.");
