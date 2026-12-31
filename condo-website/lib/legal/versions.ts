/**
 * The versions people agree to when they sign in (`terms-version`, `privacy-version` in the API's application.yaml; a
 * test compares them). With "-draft" at the end the pages say that they are not in force and stay out of search engines.
 */
export const VERSIONS = { terms: "2026-12-draft", privacy: "2026-12-draft" } as const;

/**
 * The first day a new version applies to people who already have an account ("2027-03-01"), as in `terms-change` and
 * `privacy-change` there. New accounts agree to it at once. Nothing for the first version.
 */
export const APPLIES_FROM: Partial<Record<keyof typeof VERSIONS, string>> = {};

export type LegalName = keyof typeof VERSIONS;

export const isDraft = (name: LegalName) => VERSIONS[name].endsWith("-draft");

/** A text is a paragraph, a list of texts a bullet list. */
export interface LegalSection {
  title: string;
  body: (string | string[])[];
}

export type LegalTexts = Record<LegalName, LegalSection[]>;
