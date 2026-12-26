import type { Metadata } from "next";
import { Inter, Noto_Sans_Ethiopic } from "next/font/google";

import "./globals.css";

const inter = Inter({ variable: "--font-inter", subsets: ["latin"] });
const ethiopic = Noto_Sans_Ethiopic({ variable: "--font-ethiopic", subsets: ["ethiopic"] });

export const metadata: Metadata = {
  title: { default: "Condo Ride — shared rides on fixed routes in Addis Ababa", template: "%s · Condo Ride" },
  description:
    "Book a seat on a fixed route at a set time, from a nearby stop or your condo block. Booking happens in the Condo Ride app.",
};

/** Fonts and colours. The public pages add header and footer in `(site)`; a shared trip in `(share)` stands alone. */
export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className={`${inter.variable} ${ethiopic.variable} h-full antialiased`}>
      <body className="flex min-h-full flex-col font-sans">{children}</body>
    </html>
  );
}
