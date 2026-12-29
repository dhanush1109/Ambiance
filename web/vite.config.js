import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const built = new Date();
const stamp = `${built.getDate()} ${built.toLocaleString('en-GB', { month: 'short' })} ${built.getFullYear()}, ${built.toTimeString().slice(0, 5)}`;

export default defineConfig({
  // Shown in Settings (src/services/build.js): which version is on this phone
  define: { __BUILD__: JSON.stringify(stamp) },
  plugins: [react()],
  server: {
    host: "127.0.0.1",
    port: 5173,
    strictPort: true,
    proxy: {
      "/api": "http://127.0.0.1:8787",
    },
  },
});
