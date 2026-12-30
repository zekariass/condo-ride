import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Only what the server needs, for the container image (Dockerfile). `next start` does not go with it.
  output: process.env.NEXT_STANDALONE ? "standalone" : undefined,
  experimental: {
    agentFeedback: true,
  },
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
