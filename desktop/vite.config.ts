import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// Réglages recommandés par Tauri : port fixe, et on ne surveille pas le code Rust.
export default defineConfig({
  plugins: [react()],
  clearScreen: false,
  server: {
    port: 1420,
    strictPort: true,
    watch: { ignored: ["**/src-tauri/**"] },
  },
});
