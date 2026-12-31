import type { Server } from 'node:http'
import { expect, test, type Page } from '@playwright/test'
import { protocols, startStaffApi } from './staff-api-fixture'

let backend: Server | undefined

test.beforeAll(async () => {
  backend = await startStaffApi()
})

test.afterAll(async () => {
  const server = backend
  if (server) await new Promise<void>(resolve => server.close(() => resolve()))
})

test('reviewer filters failed triage, requests reprocessing and routes another ticket manually', async ({ page }) => {
  await signIn(page, 'reviewer')
  await expect(page.getByRole('heading', { name: 'Fila de atendimentos' })).toBeVisible()

  const overview = page.getByRole('region', { name: 'Resumo dos atendimentos' })
  await expect(overview.getByRole('definition')).toHaveText(['4', '1', '0'])
  await expect(overview.getByRole('listitem').filter({ hasText: 'Sem setor' })).toContainText('3')

  await page.getByRole('link', { name: 'Falha na triagem', exact: true }).click()
  await expect(page).toHaveURL(/status=TRIAGE_FAILED/)
  const queue = page.getByRole('table', { name: 'Atendimentos na fila' })
  await expect(queue.getByRole('row')).toHaveCount(3)
  await expect(queue.getByText(protocols.pending).first()).toHaveCount(0)

  await queue.getByRole('link').filter({ hasText: protocols.reprocess }).click()
  await page.getByRole('button', { name: 'Reprocessar triagem' }).click()
  await expect(page.getByText('Reprocessamento solicitado.')).toBeVisible()
  await expect(page.getByText('Aguardando classificação da IA.')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Reprocessar triagem' })).toHaveCount(0)

  await page.getByRole('link', { name: 'Voltar à fila' }).click()
  await expect(queue.getByRole('link').filter({ hasText: protocols.reprocess })).toHaveCount(0)
  await queue.getByRole('link').filter({ hasText: protocols.manual }).click()
  await page.getByLabel('Setor de destino').selectOption('ACCOUNT_ACCESS')
  await page.getByRole('button', { name: 'Encaminhar atendimento' }).click()
  await expect(page.getByText('Atendimento encaminhado.')).toBeVisible()
  await expect(page.getByRole('table', { name: 'Atendimentos na fila' })).toHaveCount(0)

  await page.getByRole('link', { name: 'Todos', exact: true }).click()
  await page.getByRole('combobox', { name: /^Setor/ }).selectOption('ACCOUNT_ACCESS')
  await page.getByRole('button', { name: 'Filtrar' }).click()
  await expect(overview.getByRole('definition')).toHaveText(['1', '0', '0'])
  const distribution = overview.getByRole('listitem')
  await expect(distribution).toHaveCount(1)
  await expect(distribution).toContainText('Acesso à conta')
  await expect(distribution.getByText('1', { exact: true })).toBeVisible()

  await queue.getByRole('link').filter({ hasText: protocols.manual }).click()
  const history = page.getByRole('region', { name: 'Histórico de encaminhamento' })
  await expect(history.getByRole('listitem')).toContainText('Acesso à conta')
  await expect(history.getByRole('listitem')).toContainText('reviewer')
})

test('reviewer closes tickets by replying or without a reply', async ({ page }) => {
  await signIn(page, 'reviewer')
  await expect(page.getByRole('heading', { name: 'Fila de atendimentos' })).toBeVisible()

  await page.goto(`/staff/${protocols.finance}`)
  await page.getByLabel('Texto da resposta').fill('Corrigimos sua cobrança.')
  await page.getByRole('button', { name: 'Revisar resposta' }).click()
  await page.getByRole('button', { name: 'Enviar resposta' }).click()
  await expect(page.getByText('Resposta enviada ao portal do cliente. Atendimento encerrado.')).toBeVisible()
  await expect(page.getByLabel('Setor de destino')).toHaveCount(0)

  await page.goto(`/staff/${protocols.pending}`)
  await page.getByRole('button', { name: 'Encerrar sem resposta' }).click()
  await page.getByRole('button', { name: 'Confirmar encerramento' }).click()
  await expect(page.getByText('Atendimento encerrado.', { exact: true })).toBeVisible()
  await expect(page.getByText('Encerrado sem resposta por reviewer')).toBeVisible()

  await page.getByRole('link', { name: 'Voltar à fila' }).click()
  await page.getByRole('link', { name: 'Encerrado', exact: true }).click()
  await expect(page.getByRole('table', { name: 'Atendimentos na fila' }).getByRole('row')).toHaveCount(3)
})

test('login explains when there were too many attempts', async ({ page }) => {
  await signIn(page, 'blocked')
  await expect(page.getByText('Muitas tentativas de entrada. Aguarde 15 minutos e tente novamente.')).toBeVisible()
})

async function signIn(page: Page, username: string) {
  await page.goto('/staff')
  await expect(page).toHaveURL(/\/staff\/login$/)
  await page.getByLabel('Usuário').fill(username)
  await page.getByLabel('Senha', { exact: true }).fill('reviewer-test')
  await page.getByRole('button', { name: 'Entrar' }).click()
}
