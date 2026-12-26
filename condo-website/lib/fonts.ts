import { Inter, Noto_Sans_Ethiopic } from "next/font/google";

const inter = Inter({ variable: "--font-inter", subsets: ["latin"] });
const ethiopic = Noto_Sans_Ethiopic({ variable: "--font-ethiopic", subsets: ["ethiopic"] });

/** For `<html>` of every root layout. */
export const htmlClass = `${inter.variable} ${ethiopic.variable} h-full antialiased`;
export const bodyClass = "flex min-h-full flex-col font-sans";
