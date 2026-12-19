/**
 * Typed access to the shared resume-structuring core.
 *
 * The implementation is the extension's `job-autofill/src/lib/parser-core.js`, copied
 * into `./generated/parser-core.cjs` at build time (see scripts/sync-parser-core.mjs).
 * This module just adds TypeScript types over that single source of truth, so the web
 * app structures resumes identically to the extension. Pure (no DOM/network) — text in,
 * structured fields out; file→text extraction happens separately (pdf.js / mammoth).
 */
// The generated CommonJS copy carries no type declarations; types live here.
import * as core from "./generated/parser-core.cjs";

export interface ResumeExperience {
  company: string;
  title: string;
  location: string;
  startDate: string;
  endDate: string;
  current: boolean;
  bullets: string[];
}

export interface ResumeEducation {
  school: string;
  degree: string;
  field: string;
  startDate: string;
  endDate: string;
  gpa: string;
  location: string;
}

export interface ResumeLanguage {
  name: string;
  proficiency: string;
}

export interface ResumeProject {
  name: string;
  bullets: string[];
}

export interface StructuredResume {
  summary: string;
  skills: string[];
  experience: ResumeExperience[];
  education: ResumeEducation[];
  languages: ResumeLanguage[];
  projects: ResumeProject[];
}

/** Personal-profile fields confidently extractable from a resume header. */
export interface ParsedBio {
  firstName?: string;
  lastName?: string;
  email?: string;
  phone?: string;
  linkedin?: string;
  github?: string;
  website?: string;
  city?: string;
  state?: string;
}

/** A positioned PDF text item (x=left edge, y=baseline, w=advance width). */
export interface PdfTextItem {
  x: number;
  y: number;
  w: number;
  str: string;
}

const impl = core as {
  heuristicStructure: (text: string) => StructuredResume;
  parseBio: (text: string) => ParsedBio;
  splitSkills: (input: string | string[]) => string[];
  extractWordXmlText: (xml: string) => string;
  extractWordTextBoxText: (xml: string) => string;
  reconstructPdfText: (items: PdfTextItem[]) => string;
  cleanForLlm: (text: string) => string;
  looksGarbled: (text: string) => boolean;
};

/** Structure raw resume text into sections/fields (no API key, fully local). */
export function heuristicStructure(text: string): StructuredResume {
  return impl.heuristicStructure(text);
}

/** Pull name / contact / links / city-state out of the resume header. */
export function parseBio(text: string): ParsedBio {
  return impl.parseBio(text);
}

/** Split a skills blob into separate, deduped skills. */
export function splitSkills(input: string | string[]): string[] {
  return impl.splitSkills(input);
}

/** Visible paragraph text from a Word header XML part. ZIP/file I/O stays outside the core. */
export function extractWordXmlText(xml: string): string {
  return impl.extractWordXmlText(xml);
}

/** Visible text nested in Word text boxes in the main document XML. */
export function extractWordTextBoxText(xml: string): string {
  return impl.extractWordTextBoxText(xml);
}

/** Column-aware reading-order text from positioned PDF items (handles two-column resumes). */
export function reconstructPdfText(items: PdfTextItem[]): string {
  return impl.reconstructPdfText(items);
}

/** Tidy extracted resume text before sending it to the server-side LLM parser. */
export function cleanForLlm(text: string): string {
  return impl.cleanForLlm(text);
}

/** True when text extraction failed badly enough that the original PDF should be sent instead. */
export function looksGarbled(text: string): boolean {
  return impl.looksGarbled(text);
}
