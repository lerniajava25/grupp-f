import { expect, test } from 'vitest'
import config from './vite.config.ts'

test('the dev server proxies /api to the local backend', () => {
  expect(config.server?.proxy).toEqual({ '/api': 'http://localhost:8080' })
})
