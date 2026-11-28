import { defineConfig } from '@playwright/test'
import { staffApiUrl } from './tests/browser/staff-api-fixture'

const host = '127.0.0.1'
const port = '4318'
const baseURL = `http://${host}:${port}`

export default defineConfig({
  testDir: './tests/browser',
  use: { baseURL, trace: 'retain-on-failure' },
  webServer: {
    command: 'node tests/browser/start-frontend.mjs',
    url: baseURL,
    env: { HOSTNAME: host, PORT: port, TICKETIA_API_URL: staffApiUrl }
  }
})
