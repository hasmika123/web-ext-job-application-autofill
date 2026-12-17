// Point 1.6: the extension must keep organization-cap refusals separate from
// personal Free/Pro upgrade messaging.
const { makeWindow, load } = require("./harness");
let pass = 0, fail = 0;
const fails = [];
function ok(name, condition, detail) {
  if (condition) pass++;
  else { fail++; fails.push(name + (detail ? " -> " + detail : "")); }
}
function eq(name, got, want) { ok(name, JSON.stringify(got) === JSON.stringify(want), `got ${JSON.stringify(got)} want ${JSON.stringify(want)}`); }

const w = makeWindow();
load(w, "src/lib/resume-cap.js");
const cap = w.JAF.resumeCap;

const free = cap.failure(
  { message: "Free accounts keep up to 3 resumes", body: { plan: "FREE" }, upgrade: { path: "/pricing/pro", planName: "Pro" } },
  "PERSONAL",
  "https://kiwiply.com/"
);
ok("Free cap keeps the personal upgrade CTA", free.cta && free.cta.href === "https://kiwiply.com/pricing/pro");

const pro = cap.failure({ message: "Pro accounts keep up to 25 resumes", body: { plan: "PRO" }, upgrade: { path: "/pricing/enterprise" } }, "PERSONAL", "https://kiwiply.com");
ok("Pro cap has no upgrade CTA", !pro.cta && /Pro accounts/.test(pro.error));

const organization = cap.failure(
  { message: "Your organization's license keeps up to 5 resumes", body: { plan: "ORGANIZATION", limit: 5, count: 5 }, upgrade: { path: "/pricing" } },
  "ENTERPRISE",
  "https://kiwiply.com"
);
ok("Organization cap has no personal upgrade CTA", !organization.cta && /organization's license/.test(organization.error));

const staleServerPlan = cap.failure(
  { message: "Resume limit reached", body: { plan: "FREE" }, upgrade: { path: "/pricing" } },
  "ENTERPRISE",
  "https://kiwiply.com"
);
ok("Cached enterprise account also blocks a personal CTA", !staleServerPlan.cta);

if (fail) {
  console.error(`RESUME_CAP ${pass} passed, ${fail} failed`);
  for (const f of fails) console.error("- " + f);
  process.exitCode = 1;
} else {
  console.log(`RESUME_CAP ${pass} passed`);
}
