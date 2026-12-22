"use client";

import { AlertIcon, Button, CheckIcon, MailIcon } from "@kiwiply/ui";
import { SheetFrame } from "../common/ReasonSheet";

export interface OwnerActivationDialogProps {
  open: boolean;
  ownerEmail: string;
  ownerAccount?: "CREATED" | "EXISTING";
  host?: string;
  expiresAt?: string | null;
  title?: string;
  onClose: () => void;
}

function dateText(iso?: string | null): string | null {
  if (!iso) return null;
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? null : date.toLocaleDateString("en-US", { day: "numeric", month: "short", year: "numeric" });
}

/** Confirms that onboarding is email-led without exposing a password or activation token to platform staff. */
export default function OwnerActivationDialog({ open, ownerEmail, ownerAccount, host, expiresAt, title = "Owner onboarding", onClose }: OwnerActivationDialogProps) {
  const expires = dateText(expiresAt);
  const sent = Boolean(expiresAt);
  return (
    <SheetFrame id="owner-activation-sheet" open={open} onClose={onClose} title={title}>
      {open && (
        <div className="space-y-3">
          <p role="status" className="flex items-start gap-2 rounded-lg bg-v2-green-soft px-3 py-2.5 text-[13.5px] font-medium leading-snug text-v2-green-ink">
            {sent ? <MailIcon size={16} className="mt-0.5 flex-none" aria-hidden /> : <CheckIcon size={16} className="mt-0.5 flex-none" aria-hidden />}
            <span>{sent ? "The owner activation email was queued." : "No new activation email was needed."}</span>
          </p>
          {sent ? (
            <p className="text-[14px] leading-relaxed text-ink">
              A one-time link was sent to <strong>{ownerEmail}</strong>. They choose their organization password from that link{expires ? ` before ${expires}` : ""}.
            </p>
          ) : (
            <p className="text-[14px] leading-relaxed text-ink">
              <strong>{ownerEmail}</strong> already had an account, so their existing password was not changed. They can sign in at the organization address.
            </p>
          )}
          {host && <p className="text-[13px] leading-snug text-ink-soft">Organization address: <strong>{host}</strong></p>}
          <p className="flex items-start gap-2 rounded-lg bg-v2-blue-soft px-3 py-2.5 text-[13px] leading-snug text-v2-blue-ink">
            <AlertIcon size={16} className="mt-0.5 flex-none" aria-hidden />
            <span>No password or activation token is shown here. A personal Kiwiply account is never changed by this onboarding flow.</span>
          </p>
          {ownerAccount === "EXISTING" && <p className="text-[12.5px] leading-snug text-ink-soft">This organization is using the legacy shared-account behavior for this owner.</p>}
          <div className="flex justify-end pt-1">
            <Button type="button" variant="primary" onClick={onClose} className="min-h-11 sm:min-h-0">
              Continue
            </Button>
          </div>
        </div>
      )}
    </SheetFrame>
  );
}
