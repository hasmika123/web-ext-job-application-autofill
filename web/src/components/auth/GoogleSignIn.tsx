"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { buttonVariants } from "@/components/ui/Button";
import { cn } from "@/lib/cn";
import { GoogleIcon, useToast } from "@kiwiply/ui";

// The OAuth client id is NOT a secret (it's visible in every Google sign-in request), so
// it ships in the bundle as a default — overridable per-build via NEXT_PUBLIC_GOOGLE_CLIENT_ID
// (same pattern as the pinned extension id). Empty ⇒ the disabled "soon" stub.
const CLIENT_ID =
  process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID ||
  "482405713424-qtq3seoa0d8bg0e26f2bpisnqvjgt15o.apps.googleusercontent.com";

// Minimal typing for the slice of Google Identity Services we use (avoids `any`).
type GoogleId = {
  initialize: (cfg: { client_id: string; callback: (r: { credential?: string }) => void }) => void;
  renderButton: (el: HTMLElement, opts: Record<string, unknown>) => void;
};
declare global {
  interface Window {
    google?: { accounts: { id: GoogleId } };
  }
}

// GIS `initialize` is GLOBAL and warns if called more than once. Initialize it a single time
// and route the credential to whichever button is currently mounted via `activeHandler`
// (updated on each mount), so login↔signup tab switches don't re-initialize.
let gisInitialized = false;
let activeHandler: ((resp: { credential?: string }) => void) | null = null;

export type GoogleSignInError = {
  status: number;
  code?: string;
  message: string;
};

/** Only a same-site relative path is allowed as a post-login redirect (no open redirects). */
function safeNext(next?: string): string | null {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")) return null;
  return next;
}

/**
 * "Sign in with Google" via Google Identity Services. Renders Google's official button,
 * receives the ID-token credential in the browser, and posts it to our BFF
 * (`/api/auth/google`) which verifies it and sets our session cookies — then we route on,
 * honoring `?next`. When no client id is configured this falls back to a disabled stub so
 * the layout (with its "or" divider) still reads correctly.
 */
export default function GoogleSignIn({
  next,
  variant = "default",
  onError,
}: {
  next?: string;
  variant?: "default" | "tile" | "tenant";
  onError?: (error: GoogleSignInError) => void;
}) {
  const router = useRouter();
  const toast = useToast();
  const branded = variant === "tile" || variant === "tenant";
  const tenant = variant === "tenant";
  const ref = useRef<HTMLDivElement>(null);
  const onErrorRef = useRef(onError);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    onErrorRef.current = onError;
  }, [onError]);

  useEffect(() => {
    if (!CLIENT_ID || !ref.current) return;
    let cancelled = false;
    const host = ref.current;

    // This mount's credential handler (captures the current `next`/router/setError).
    activeHandler = (resp) => {
      if (cancelled || !resp || !resp.credential) return;
      void (async () => {
        try {
          const r = await fetch("/api/auth/google", {
            method: "POST",
            headers: { "content-type": "application/json" },
            body: JSON.stringify({ credential: resp.credential }),
          });
          if (cancelled) return;
          if (!r.ok) {
            const d = (await r.json().catch(() => ({}))) as { code?: unknown; error?: unknown };
            const failure: GoogleSignInError = {
              status: r.status,
              code: typeof d.code === "string" ? d.code : undefined,
              message: typeof d.error === "string" ? d.error : "Google sign-in failed. Please try again.",
            };
            if (onErrorRef.current) onErrorRef.current(failure);
            else if (branded) toast({ title: failure.message, variant: "error" });
            else setError(failure.message);
            return;
          }
          router.push(safeNext(next) ?? (tenant ? "/" : "/dashboard"));
          router.refresh();
        } catch {
          if (!cancelled) {
            const failure: GoogleSignInError = { status: 0, message: "Network error during sign-in." };
            if (onErrorRef.current) onErrorRef.current(failure);
            else if (branded) toast({ title: failure.message, variant: "error" });
            else setError(failure.message);
          }
        }
      })();
    };

    const init = () => {
      if (cancelled || !window.google || !host) return;
      if (!gisInitialized) {
        window.google.accounts.id.initialize({
          client_id: CLIENT_ID,
          callback: (resp) => activeHandler?.(resp),
        });
        gisInitialized = true;
      }
      host.innerHTML = "";
      window.google.accounts.id.renderButton(host, { theme: "outline", size: "large", text: "continue_with", shape: "pill", width: variant === "tile" ? 240 : 360 });
    };

    if (window.google) {
      init();
    } else {
      let s = document.getElementById("gsi-client") as HTMLScriptElement | null;
      if (!s) {
        s = document.createElement("script");
        s.id = "gsi-client";
        s.src = "https://accounts.google.com/gsi/client";
        s.async = true;
        s.defer = true;
        document.head.appendChild(s);
      }
      s.addEventListener("load", init);
    }
    return () => {
      cancelled = true;
    };
  }, [next, router, branded, tenant, toast, variant]);

  // Board look: an outlined "Google" tile in the three-up social row. Google only issues the ID
  // token through its own rendered button, so that official button is laid (invisible, scaled to
  // cover the tile) over our styled tile and receives the real click.
  if (branded) {
    const tileClass = tenant
      ? "relative h-[50px] w-full overflow-hidden rounded-xl border border-[var(--brand-border)] bg-white/70 shadow-[0_2px_8px_rgba(27,31,94,0.05)] transition-colors hover:bg-white focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-[var(--brand-solid)]"
      : "relative h-12 overflow-hidden rounded-[12px] border border-line bg-paper shadow-[0_2px_8px_rgba(27,31,94,0.05)] transition-colors hover:bg-paper-2 focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-accent";
    const label = tenant ? "Continue with Google" : "Google";
    const face = (
      <span
        aria-hidden
        className="pointer-events-none absolute inset-0 flex items-center justify-center gap-2 text-[14px] font-semibold text-v2-navy sm:text-[15px]"
      >
        <GoogleIcon size={20} /> {label}
      </span>
    );
    if (!CLIENT_ID) {
      return (
        <button type="button" disabled title="Coming soon" aria-label={`${label} (coming soon)`} data-sso="google" className={cn(tileClass, "cursor-not-allowed opacity-70")}>
          {face}
          <span className="sr-only">{label} (coming soon)</span>
        </button>
      );
    }
    return (
      <div role="group" aria-label={label} data-sso="google" className={tileClass}>
        {face}
        <div ref={ref} className="absolute inset-0 flex origin-center scale-[1.3] items-center justify-center opacity-[0.02]" />
      </div>
    );
  }

  if (!CLIENT_ID) {
    return (
      <button type="button" disabled title="Coming soon" className={cn(buttonVariants("ghost"), "w-full cursor-not-allowed gap-2.5 opacity-70")}>
        <GoogleIcon size={18} /> Continue with Google
        <span className="text-xs font-normal text-muted">soon</span>
      </button>
    );
  }

  return (
    <div className="flex flex-col items-center gap-2">
      <div ref={ref} className="flex min-h-[40px] w-full justify-center" />
      {error && (
        <p role="alert" className="text-sm font-medium text-danger-text">
          {error}
        </p>
      )}
    </div>
  );
}
