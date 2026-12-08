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
        // Start the product list request in parallel with the JS bundle download.
        {
          tag: "link",
          attrs: {
            rel: "preload",
            as: "fetch",
            href: `${apiOrigin}/api/products`,
            crossorigin: "anonymous",
          },
          injectTo: "head",
        },
      ];
    },
  };
}

// Inlines the (small) generated CSS bundle into index.html so first paint does not
// wait on a separate render-blocking /assets/*.css request.
function inlineCssPlugin() {
  return {
    name: "inline-css",
    apply: "build",
    enforce: "post",
    generateBundle(_options, bundle) {
      const htmlAsset = Object.values(bundle).find(
        (file) => file.type === "asset" && file.fileName === "index.html",
      );
      if (!htmlAsset) return;
      let html = String(htmlAsset.source);
      for (const [fileName, file] of Object.entries(bundle)) {
        if (file.type !== "asset" || !fileName.endsWith(".css")) continue;
        const linkPattern = new RegExp(
          `<link[^>]*href="[^"]*${fileName.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}"[^>]*>`,
        );
        if (!linkPattern.test(html)) continue;
        const css = String(file.source).replace(/<\/style/gi, "<\\/style");
        html = html.replace(linkPattern, () => `<style>${css}</style>`);
        delete bundle[fileName];
      }
      htmlAsset.source = html;
    },
  };
}

export default defineConfig(({ mode }) => ({
  plugins: [react(), apiPreconnectPlugin(mode), inlineCssPlugin()],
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
