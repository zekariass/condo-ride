import type { Metadata } from "next";
import { Inter, Noto_Sans_Ethiopic } from "next/font/google";

import "./globals.css";

const inter = Inter({ variable: "--font-inter", subsets: ["latin"] });
const ethiopic = Noto_Sans_Ethiopic({ variable: "--font-ethiopic", subsets: ["ethiopic"] });

export const metadata: Metadata = {
  title: { default: "Condo Ride Admin", template: "%s · Condo Ride Admin" },
  description: "Staff console for Condo Ride operations.",
  robots: { index: false, follow: false },
};

/** Document shell. The console (sidebar) lives in app/(console); staff sign-in in app/(auth). */
export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className={`${inter.variable} ${ethiopic.variable} h-full antialiased`}>
      <body className="min-h-full font-sans">{children}</body>
    </html>
  );
}
