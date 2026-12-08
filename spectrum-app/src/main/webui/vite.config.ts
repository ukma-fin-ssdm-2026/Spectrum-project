/// <reference types="vitest/config" />
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// The build goes straight into the Quarkus resources, so the API serves the client from "/".
// In development, `npm run dev` proxies the API to a Quarkus dev server on port 8080.
const api = process.env.SPECTRUM_API ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react()],
  build: {
    outDir: "../../../target/classes/META-INF/resources",
    emptyOutDir: true,
  },
  server: {
    proxy: {
      "/v1": api,
      "/api-docs": api,
    },
  },
  test: {
    environment: "jsdom",
    setupFiles: ["./src/test-setup.ts"],
  },
});
