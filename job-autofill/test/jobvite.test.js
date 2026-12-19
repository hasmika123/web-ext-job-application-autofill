// Jobvite replay coverage is shaped from the public rendered form after its
// location gate. Dynamic jv-field IDs are intentionally not used as selectors;
// the captured contract uses autocomplete, visible labels, fieldset legends,
// and the first Jobvite attachment input. No submit action is exercised.
const fs = require("fs");
const path = require("path");
const { makeWindow, load } = require("./harness");

let pass = 0; let fail = 0; const fails = [];
function ok(name, condition, detail) {
  if (condition) pass++;
  else fails.push(name + (detail ? " -> " + detail : ""));
  if (!condition) fail++;
}

const SRC = [
  "src/config/rules.js", "src/lib/rules-store.js", "src/lib/schema.js",
  "src/content/adapters/base.js", "src/content/adapters/generic.js",
];
const html = fs.readFileSync(path.join(__dirname, "fixtures", "jobvite-apply.html"), "utf8");
const w = makeWindow(html, { url: "https://jobs.jobvite.com/cs-demo/job/synthetic/apply" });
SRC.forEach((file) => load(w, file));

const values = {
  firstName: "Alex", lastName: "Taylor", email: "alex.taylor.qa@example.com",
  phone: "+1 415-555-0142", race: "Decline to Self Identify", authorizedToWork: true,
};
const adapter = w.JAF.genericAdapter;
const plan = adapter.plan(values);
const byField = Object.fromEntries(plan.map((item) => [item.field, item]));

ok("Jobvite firstName uses autocomplete", byField.firstName && byField.firstName.el.autocomplete === "given-name");
ok("Jobvite lastName uses autocomplete", byField.lastName && byField.lastName.el.autocomplete === "family-name");
ok("Jobvite email uses autocomplete", byField.email && byField.email.el.autocomplete === "email");
ok("Jobvite phone uses autocomplete", byField.phone && byField.phone.el.autocomplete === "tel");
ok("Jobvite EEO select uses its visible label", byField.race && byField.race.el.id === "jv-field-qa-race");
ok("Jobvite radio legend maps authorization", byField.authorizedToWork && byField.authorizedToWork.kind === "boolean");
ok("Jobvite resume input is selected before other attachments", adapter.fileInput() === w.document.getElementById("file-input-0"));
ok("Jobvite final action is never planned", !plan.some((item) => item.el.matches && item.el.matches("button[type=submit]")));

console.log(`\n[jobvite] ${pass} passed, ${fail} failed`);
if (fails.length) {
  fails.forEach((message) => console.log("  x " + message));
  process.exit(1);
}
console.log("[jobvite] All green.");
