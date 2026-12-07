import { defineConfig, loadEnv } from "vite";
import react from "@vitejs/plugin-react";

function apiPreconnectPlugin(mode) {
  const env = loadEnv(mode, process.cwd(), "");
  const rawBaseUrl = (env.VITE_API_BASE_URL || "").trim();
  let apiOrigin = "";
  try {
    if (rawBaseUrl) {
      const parsed = new URL(rawBaseUrl);
      if (parsed.protocol === "http:" || parsed.protocol === "https:") {
        apiOrigin = parsed.origin;
      }
    }
  } catch {
    apiOrigin = "";
  }

  return {
    name: "api-preconnect-links",
    transformIndexHtml() {
      if (!apiOrigin) return [];
      return [
        { tag: "link", attrs: { rel: "dns-prefetch", href: apiOrigin }, injectTo: "head" },
        {
          tag: "link",
          attrs: { rel: "preconnect", href: apiOrigin, crossorigin: "" },
          injectTo: "head",
        },
      ];
    },
  };
}

export default defineConfig(({ mode }) => ({
  plugins: [react(), apiPreconnectPlugin(mode)],
  server: {
    host: "localhost",
    port: 2000,
    strictPort: true,
  },
  test: {
    environment: "jsdom",
    setupFiles: "./src/test/setup.js",
    include: ["src/test/**/*.test.{js,jsx}"],
  },
}));
