"use client";

import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { CheckIcon, ErrorState, Skeleton, Switch, useToast } from "@kiwiply/ui";
import { CARD } from "@/components/ent/dashboard/parts";
import {
  MATCHING_EXPLAINER,
  MATCHING_UNAVAILABLE,
  fetchMatchingSettings,
  saveMatchingSettings,
  type MatchingResult,
  type MatchingSettings,
} from "@/lib/ent/matching-settings";

/** Organization Settings, Matching: one audited org opt-in in front of the nightly producer. */
export default function MatchingSettingsSection({ orgId }: { orgId: number }) {
  const toast = useToast();
  const [data, setData] = useState<MatchingSettings | null>(null);
  const [status, setStatus] = useState<"loading" | "ready" | "failed" | "denied">("loading");
  const [saved, setSaved] = useState(false);
  const dataRef = useRef<MatchingSettings | null>(null);
  const tick = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    dataRef.current = data;
  }, [data]);
  useEffect(
    () => () => {
      if (tick.current) clearTimeout(tick.current);
    },
    [],
  );

  const adopt = useCallback((settings: MatchingSettings) => setData(settings), []);
  const load = useCallback(async () => {
    setStatus("loading");
    const result = await fetchMatchingSettings(orgId);
    if (result.kind === "OK") {
      adopt(result.settings);
      setStatus("ready");
    } else setStatus(result.kind === "DENIED" ? "denied" : "failed");
  }, [orgId, adopt]);

  useEffect(() => {
    const timer = setTimeout(() => void load(), 0);
    return () => clearTimeout(timer);
  }, [load]);

  const flashSaved = () => {
    setSaved(true);
    if (tick.current) clearTimeout(tick.current);
    tick.current = setTimeout(() => setSaved(false), 2000);
  };

  const apply = async (enabled: boolean, title: string, undo?: boolean) => {
    const before = dataRef.current;
    if (!before) return;
    setSaved(false);
    const result: MatchingResult = await saveMatchingSettings(orgId, { enabled });
    if (result.kind === "OK") {
      adopt(result.settings);
      flashSaved();
      toast({ title, variant: "success", action: undo === undefined ? undefined : { label: "Undo", onClick: () => void apply(undo, "Change undone") } });
      return;
    }
    setData(before);
    if (result.kind === "DENIED" || result.kind === "PLATFORM_OFF") void load();
    if (result.kind !== "DEMO") toast({ title: "Not saved", description: result.kind === "INVALID" ? result.message : "That change was not saved. Nothing changed.", variant: "error" });
  };

  const toggle = (enabled: boolean) => {
    const before = dataRef.current;
    if (!before) return;
    setData({ ...before, enabled });
    void apply(enabled, enabled ? "Nightly matching is on" : "Nightly matching is off", !enabled);
  };

  if (status === "loading") return <Skeleton className="h-56 w-full rounded-2xl" />;
  if (status === "denied") return null;
  if (status === "failed" || !data) return <ErrorState what="the Matching settings" description="Please refresh in a moment." onRetry={() => void load()} />;

  const off = !data.platformEnabled;
  const { consultants: licensed, total, featureName } = data.licensed;
  const person = (count: number) => (count === 1 ? "consultant" : "consultants");

  return (
    <section aria-labelledby="org-set-matching" className={`${CARD} p-5`} data-org-matching>
      <h2 id="org-set-matching" className="text-[16px] font-bold text-ink">
        Matching
      </h2>
      <p className="mt-2 text-[13px] leading-snug text-ink-soft" data-matching-explainer>
        {MATCHING_EXPLAINER}
      </p>
      {off ? (
        <p role="status" data-matching-unavailable className="mt-3 rounded-lg bg-paper-2 px-3 py-2 text-[13px] text-ink-soft">
          {MATCHING_UNAVAILABLE}
        </p>
      ) : null}

      <div className="mt-4 flex items-center gap-3">
        <div className="min-w-0 flex-1">
          <Switch
            label="Create nightly AI job matches"
            description="Only licensed consultants with the required matching consent can receive them."
            checked={data.enabled && !off}
            disabled={off}
            onCheckedChange={toggle}
          />
        </div>
        <span aria-live="polite" title={saved ? "Saved" : undefined} data-saved-tick={saved ? "" : undefined} className="inline-flex h-5 w-5 flex-none items-center justify-center text-green-600">
          {saved ? (
            <>
              <CheckIcon size={16} />
              <span className="sr-only">Saved</span>
            </>
          ) : null}
        </span>
      </div>

      <p className="mt-4 text-[13px] text-ink-soft" data-matching-licensed>
        {total === 0
          ? "You have no active consultants yet."
          : licensed === 0
            ? `No consultant's license includes ${featureName} yet, so no one can receive nightly matches until you add it.`
            : `${licensed} of ${total} active ${person(total)} ${total === 1 ? "has" : "have"} ${featureName} on their license.`}{" "}
        <Link href="/w/admin/consultants" className="font-semibold text-accent underline-offset-2 hover:underline" data-matching-consultants-link>
          Consultants
        </Link>
      </p>
    </section>
  );
}
