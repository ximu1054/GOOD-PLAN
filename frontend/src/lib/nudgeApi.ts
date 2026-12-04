import type { components } from './api-schema'

export type NudgeData = components['schemas']['NudgeResponse']

export async function getNudge(): Promise<NudgeData> {
  const res = await fetch('/api/home/nudge')
  if (!res.ok) {
    throw new Error(`请求失败：${res.status}`)
  }
  return res.json()
}

export async function dismissNudge(): Promise<void> {
  const res = await fetch('/api/home/nudge/dismiss', { method: 'PUT' })
  if (!res.ok) {
    throw new Error(`请求失败：${res.status}`)
  }
}

export async function setNudgeEnabled(enabled: boolean): Promise<void> {
  const res = await fetch('/api/home/nudge/settings', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ enabled }),
  })
  if (!res.ok) {
    throw new Error(`请求失败：${res.status}`)
  }
}
