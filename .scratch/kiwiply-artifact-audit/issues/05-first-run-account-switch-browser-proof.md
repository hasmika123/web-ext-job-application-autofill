# First-run and account-switch browser proof

Type: task
Status: resolved
Triage: ready-for-agent
Owner: Codex
Started: 2026-12-05
Blocked by: none

## Problem

Point 1.5 requires evidence that a new extension install starts at the personal Kiwiply connection route and that changing between personal and enterprise accounts does not expose the previous account's local profile, resumes, answers, or organization cache.

## Artifact claim to verify

The extension must support first run, personal connection, enterprise connection, switching enterprise organizations, disconnect, expired-session recovery, reconnect, and visible active-account identification.

## Evidence before this ticket

- `job-autofill/src/background/service-worker.js` already opens `buildWebOrigin() + "/connect"` on install and has one-account `accountSwitched`/`forgetAccount` handling.
- `job-autofill/entrypoints/panel/HomeView.tsx` already labels the connected account and sends `Switch account` to the web `/connect` flow.
- `job-autofill/test/enterprise_accounts.test.js` proves the cache-clearing decisions in a mocked service-worker environment, but the browser runtime and drawer had not been exercised.

## Exact work

Add a local Chrome browser check that loads the built extension in a throwaway profile and covers the real external-message/storage/UI seam:

1. Verify a new install opens the personal `/connect` route.
2. Verify no-account and personal-account drawer states.
3. Connect personal → enterprise and prove the old mirror/cache is removed before the new session is visible.
4. Connect enterprise organization A → organization B and prove the old organization cache is removed.
5. Send the web `signedOut` signal and prove the session and account-bound mirror are cleared.
6. Use a local 401 API fixture to prove a failed refresh clears the expired session.
7. Reconnect a different account and prove stale data from the expired account is not reused.

## Exact fix

Use the existing service-worker `KIWIPLY_CONNECT` and `KIWIPLY_SYNC` protocols; do not add a second authentication path. The browser check must inspect `chrome.storage.local` and the actual drawer account label after each transition. Keep the fixture local and use synthetic tokens only; do not log in to, publish to, or mutate a production account.

## Acceptance criteria

- The check is runnable from `web/` with `npm run test:extension-account-state` after the extension build exists.
- It uses a throwaway Chrome profile and leaves no persistent test data.
- It verifies the personal install destination, cache isolation, disconnect/expiry behavior, reconnect, and visible account identity.
- Any failure reports the transition and last observed storage value rather than silently passing.

## Safety boundary

Do not change the artifact's ignored “Launch and operations” section. Do not publish, sign, install, revoke, or change a real organization extension. Do not use real account credentials.

## Comments

### 2026-12-05 — Codex

Ticket created and claimed. Implementing the browser-level state-machine proof against a local fixture and the real unpacked extension.

### 2026-12-05 — Codex implementation

Implemented `web/scripts/extension-account-state-check.mjs` and exposed it as `web` script `test:extension-account-state`.

The check loads the existing built Chrome extension through Chrome DevTools in a throwaway profile and uses a local loopback fixture only. It does not use production credentials or call the production API. It verifies:

- a fresh install opens `https://kiwiply.com/connect`;
- a new profile shows the personal sign-in entry point;
- personal, Acme Staffing, and Beta Talent sessions are handed off through the real `KIWIPLY_CONNECT` external-message path;
- the drawer visibly identifies the active personal or enterprise account;
- personal → enterprise and enterprise organization A → B remove the old profile, resumes, answers, and workspace cache before the new session is asserted;
- `KIWIPLY_SYNC` `signedOut` removes the active session and account-bound mirror;
- a local 401 from `/api/profile/version` plus rejected refresh requests clears the usable expired session;
- reconnecting the personal account after expiry cannot reuse stale enterprise data.

Verification command:

`npm.cmd run test:extension-account-state --workspace web`

Result: `ACCOUNT_STATE 20 passed`.

The first run exposed two test-harness assertion mistakes, not product failures: the browser stores a cleared token as `{}` in the expiry path, and the local fixture needed a consistent loopback host. Both were corrected; the final run passed all 20 checks.

No production runtime code, account data, publication, signing, or distribution state was changed for this ticket.

## Answer

Point 1.5 is browser-proven for the local built extension. First run goes to the personal `/connect` route, switching accounts clears the previous account's local data, the drawer names the active account, disconnect returns to the sign-in state, failed refresh removes the usable session, and reconnecting another account does not inherit stale enterprise data. The evidence is the 20-pass Chrome check at `web/scripts/extension-account-state-check.mjs`.
