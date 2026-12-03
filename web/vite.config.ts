import { defineConfig } from "vitest/config";
import preact from "@preact/preset-vite";

// The app is plain static files with hash routes (#/...), so it can be hosted anywhere and moved to another address later.
export default defineConfig({
  plugins: [preact()],
  base: "./",
  test: { environment: "jsdom", setupFiles: ["src/test-setup.ts"] },
});
