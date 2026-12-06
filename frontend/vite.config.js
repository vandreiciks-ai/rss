import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Path the site is served under. Locally /rss/ (Tomcat context path); the Docker build for Render
// sets VITE_BASE_PATH=/ so the site runs at the domain root (https://rssfeedscreen.com/).
const base = process.env.VITE_BASE_PATH || '/rss/'
const backend = { target: 'http://localhost:8080', changeOrigin: true }

export default defineConfig({
  base,
  plugins: [react()],
  build: {
    // Bundled into the WAR: Spring Boot serves files from classpath:/static.
    outDir: '../backend/src/main/resources/static',
    emptyOutDir: true
  },
  server: {
    port: 3000,
    proxy: {
      [`${base}api`]: backend,
      [`${base}sitemap.xml`]: backend,
      [`${base}robots.txt`]: backend
    }
  }
})
