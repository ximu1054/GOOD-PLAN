import type { components } from './api-schema'

export type RejoinData = components['schemas']['RejoinResponse']

export async function getRejoin(): Promise<RejoinData> {
  const res = await fetch('/api/home/rejoin')
  if (!res.ok) {
    throw new Error(`请求失败：${res.status}`)
  }
  return res.json()
}
