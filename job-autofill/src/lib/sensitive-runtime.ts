import { redactSensitive } from "@kiwiply/ui";

type SensitiveRuntime = {
  JAF?: {
    sensitive?: {
      redact: (text: string) => string;
    };
  };
};

const runtime = globalThis as typeof globalThis & SensitiveRuntime;
const JAF = runtime.JAF ?? (runtime.JAF = {});

JAF.sensitive = Object.freeze({ redact: redactSensitive });
