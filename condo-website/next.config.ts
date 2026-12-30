import type { NextConfig } from "next";

import { PAGES } from "./lib/site";

const nextConfig: NextConfig = {
  // Only what the server needs, for the container image (Dockerfile). `next start` does not go with it.
  output: process.env.NEXT_STANDALONE ? "standalone" : undefined,
  experimental: {
    agentFeedback: true,
    globalNotFound: true,
  },
  headers: () => [
    // A share link is a secret: it must not reach search engines, other sites or shared caches.
    {
      source: "/t/:path*",
      headers: [
        { key: "Referrer-Policy", value: "no-referrer" },
        { key: "X-Robots-Tag", value: "noindex, nofollow" },
        { key: "Cache-Control", value: "private, no-store" },
      ],
    },
    // Payment providers add references to the address.
    { source: "/payment-return", headers: [{ key: "Referrer-Policy", value: "no-referrer" }] },
  ],
  // Addresses without a language: Amharic when the browser asks for it first, else English.
  redirects: () =>
    PAGES.flatMap((page) => [
      { source: page || "/", destination: `/am${page}`, permanent: false, has: [{ type: "header" as const, key: "accept-language", value: "am.*" }] },
      { source: page || "/", destination: `/en${page}`, permanent: false },
    ]),
  cacheComponents: true,
  partialPrefetching: true,
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
