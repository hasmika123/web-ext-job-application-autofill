/* The panel's resume-cap decision is kept as a small vanilla helper so the same
 * server error matrix can be tested without booting the React drawer. */
(function () {
  const JAF = (globalThis.JAF = globalThis.JAF || {});

  function failure(error, accountKind, webOrigin) {
    const e = error && typeof error === "object" ? error : {};
    const body = e.body && typeof e.body === "object" ? e.body : {};
    const organization = body.plan === "ORGANIZATION" || accountKind === "ENTERPRISE";

    // PRO and ORGANIZATION are already at their server-assigned ceiling. Neither
    // state should be presented with a personal-plan upgrade CTA.
    if (body.plan === "PRO" || organization) {
      return {
        ok: false,
        error:
          e.message ||
          (organization
            ? "Your organization has reached its resume limit — archive one to add another, or ask your organization admin."
            : "Pro accounts keep up to 25 resumes — archive one to add another."),
      };
    }

    const up = e.upgrade;
    const origin = typeof webOrigin === "string" ? webOrigin.replace(/\/+$/, "") : "";
    const cta = up && typeof up.path === "string" && up.path.startsWith("/")
      ? { href: origin + up.path, label: "See " + (up.planName || up.planKey || "Pro") }
      : { href: origin + "/pricing", label: "See Pro" };
    return {
      ok: false,
      error: e.message || "Free accounts keep up to 3 resumes — archive one, or upgrade to Pro.",
      cta,
    };
  }

  JAF.resumeCap = Object.freeze({ failure });
})();
