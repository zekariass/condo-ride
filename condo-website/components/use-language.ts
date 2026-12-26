"use client";

import { useState, useSyncExternalStore } from "react";

import type { Language } from "@/lib/shared-trip";

const LANGUAGE_KEY = "condo-ride.language";
const languageChanged = new EventTarget();

function readLanguage(): Language {
  try {
    const chosen = localStorage.getItem(LANGUAGE_KEY);
    if (chosen === "am" || chosen === "en") return chosen;
  } catch {
    // Storage is blocked: the browser's language counts.
  }
  return navigator.language.startsWith("am") ? "am" : "en";
}

/** For pages that stand alone, whose address has no language: the last choice, else the browser's language. */
export function useLanguage(): [Language, (next: Language) => void] {
  const [picked, setPicked] = useState<Language | null>(null);
  const stored = useSyncExternalStore(
    (changed) => {
      languageChanged.addEventListener("change", changed);
      return () => languageChanged.removeEventListener("change", changed);
    },
    readLanguage,
    () => "en" as const,
  );
  return [
    picked ?? stored,
    (next) => {
      setPicked(next);
      try {
        localStorage.setItem(LANGUAGE_KEY, next);
      } catch {
        // Kept for this visit only.
      }
      languageChanged.dispatchEvent(new Event("change"));
    },
  ];
}
