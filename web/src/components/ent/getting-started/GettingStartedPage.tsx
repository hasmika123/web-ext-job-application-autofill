import type { ReactNode } from "react";
import Link from "next/link";
import { ArrowRightIcon, CheckIcon, DownloadIcon, FileTextIcon, LinkIcon, SearchIcon, ShieldCheckIcon, buttonVariants, cn } from "@kiwiply/ui";
import { AUTH_CARD_COLUMN, LoginBackdrop } from "@/components/ent/login/AuthBackdrop";
import TenantLogo from "@/components/ent/login/TenantLogo";

/**
 * Tenant first-run guide (artifact audit 1.4). This is deliberately a guide, not a second connection flow:
 * `/connect` remains the only handoff route and the install URL is an input so 1.3 can later provide an organization's
 * own store item without changing this page.
 */
export default function GettingStartedPage({ name, logoUrl, installUrl }: { name: string; logoUrl?: string | null; installUrl: string }) {
  return (
    <main id="getting-started-main" className="tenant-sky relative isolate min-h-dvh overflow-x-hidden text-[var(--brand-900)]" data-getting-started>
      <a href="#getting-started-main" className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-lg focus:bg-[var(--brand-solid)] focus:px-3 focus:py-2 focus:text-sm focus:font-semibold focus:text-[var(--on-brand)]">
        Skip to setup guide
      </a>
      <LoginBackdrop />
      <div className={`mx-auto flex min-h-dvh w-full max-w-[1600px] flex-col items-center justify-center px-3 py-6 ${AUTH_CARD_COLUMN}`}>
        <section className="tenant-glass w-full max-w-[560px] rounded-[28px] px-5 py-6 sm:px-7 sm:py-7" aria-labelledby="getting-started-title">
          <header className="mb-5 grid grid-cols-[minmax(0,1fr)_auto] items-center gap-4 border-b border-[var(--brand-border)] pb-5">
            <div className="min-w-0 flex-1">
              <p className="text-[11px] font-semibold uppercase tracking-[0.16em] text-[var(--brand-700)]">Setup guide</p>
              <h1 id="getting-started-title" className="mt-1 max-w-[20ch] text-balance font-body text-[26px] font-extrabold leading-[1.08] tracking-tight sm:text-[30px]">
                Get started with {name}
              </h1>
            </div>
            <div className="flex items-center gap-4 self-center">
              <span aria-hidden className="h-10 w-px shrink-0 translate-y-3 rounded-full bg-[var(--brand-border)]" />
              <div className="grid h-[58px] w-[78px] shrink-0 place-items-center rounded-2xl p-1.5" data-getting-started-logo>
                <TenantLogo name={name} logoUrl={logoUrl} size="slot" />
              </div>
            </div>
          </header>

          <p className="mb-4 max-w-[52ch] text-[14px] leading-snug text-[var(--brand-800)]">
            Complete these steps once, then use your profile and resume to move through applications with less repetition.
          </p>

          <div aria-label="Getting started steps">
            <GuideStep number="1" title="Install the browser extension" body="Install it in the browser where you apply for jobs. Return here when it is ready.">
              <a
                href={installUrl}
                target="_blank"
                rel="noopener noreferrer"
                data-getting-started-install
                className={cn(buttonVariants("accent", "sm"), "mt-2 w-full sm:w-auto")}
              >
                Install the extension <DownloadIcon size={17} aria-hidden />
              </a>
            </GuideStep>

            <GuideStep number="2" title={`You’re signed in to ${name}`} body="This guide is connected to your organization account, so the extension can use the right workspace." complete />

            <GuideStep number="3" title="Connect the extension" body="Open the connection page and allow it to sign the extension in to this account. It only takes a moment.">
              <Link href="/connect" data-getting-started-connect className={cn(buttonVariants("accent-soft", "sm"), "mt-2 w-full sm:w-auto")}>
                Connect the extension <LinkIcon size={17} aria-hidden />
              </Link>
            </GuideStep>

            <GuideStep number="4" title="Prepare your profile and resume" body="Keep your profile current and choose the resume you want to use before you open an application.">
              <div className="mt-3 flex flex-col gap-2 sm:flex-row">
                <Link href="/w/consultant/profile" data-getting-started-profile className={cn(buttonVariants("accent-soft", "sm"), "min-w-[124px] justify-between sm:justify-center")}>
                  <FileTextIcon size={16} aria-hidden /> Profile <ArrowRightIcon size={14} aria-hidden />
                </Link>
                <Link href="/w/consultant/resumes" data-getting-started-resumes className={cn(buttonVariants("accent-soft", "sm"), "min-w-[124px] justify-between sm:justify-center")}>
                  <FileTextIcon size={16} aria-hidden /> Resumes <ArrowRightIcon size={14} aria-hidden />
                </Link>
              </div>
            </GuideStep>

            <GuideStep number="5" title="Open a job, review the fill, and submit yourself" body="When you are ready, open a supported job page. The extension fills the fields from your profile and selected resume; you review everything and press Submit yourself.">
              <Link href="/w/consultant/opportunities?tab=browse" data-getting-started-jobs className={cn(buttonVariants("accent", "sm"), "mt-2 w-full sm:w-auto")}>
                Find opportunities <SearchIcon size={17} aria-hidden />
              </Link>
            </GuideStep>
          </div>

          <aside className="mt-4 flex items-start gap-2.5 rounded-xl border border-[var(--brand-border)] bg-[var(--brand-subtle)] px-3 py-2.5 text-[13px] leading-snug text-[var(--brand-800)]" data-no-submit-note>
            <ShieldCheckIcon size={18} className="mt-0.5 shrink-0 text-[var(--brand-700)]" aria-hidden />
            <p>
              You stay in control: {name} Autofill never submits an application for you. Review each field before you submit.
            </p>
          </aside>
        </section>
      </div>
    </main>
  );
}

function GuideStep({ number, title, body, complete, children }: { number: string; title: string; body: string; complete?: boolean; children?: ReactNode }) {
  return (
    <article className={cn("flex items-start gap-3 py-3", number !== "1" && "border-t border-[var(--brand-border)]")} data-guide-step={number}>
      <div className="flex items-start gap-2.5">
        <span
          className={cn(
            "grid h-7 w-7 shrink-0 place-items-center rounded-full text-[12px] font-bold",
            complete ? "bg-[var(--brand-solid)] text-[var(--on-brand)]" : "bg-[var(--brand-subtle)] text-[var(--brand-700)]",
          )}
          aria-label={complete ? `Step ${number} complete` : `Step ${number}`}
        >
          {complete ? <CheckIcon size={17} strokeWidth={2.6} aria-hidden /> : number}
        </span>
        <div className="min-w-0 flex-1">
          <h2 className="text-balance font-body text-[15px] font-extrabold leading-tight tracking-tight text-[var(--brand-900)]">{title}</h2>
          <p className="mt-1 text-[13px] leading-snug text-[var(--brand-800)]">{body}</p>
          {children}
        </div>
      </div>
    </article>
  );
}
