import type { Metadata } from "next";

import "./globals.css";
import { Missing } from "@/components/missing";
import { bodyClass, htmlClass } from "@/lib/fonts";

export const metadata: Metadata = { title: "Page not found · Condo Ride", robots: { index: false } };

export default function GlobalNotFound() {
  return (
    <html lang="en" className={htmlClass}>
      <body className={bodyClass}>
        <Missing />
      </body>
    </html>
  );
}
