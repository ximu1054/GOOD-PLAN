import type { components } from './api-schema'

export type StatsData = components['schemas']['StatsResponse']
export type ProgressData = components['schemas']['ProgressResponse']

export async function getStats(): Promise<StatsData> {
  const res = await fetch('/api/home/stats')
  if (!res.ok) {
    throw new Error(`请求失败：${res.status}`)
  }
  return res.json()
}

export async function getProgress(weeks = 8): Promise<ProgressData> {
  const res = await fetch(`/api/home/progress?weeks=${weeks}`)
  if (!res.ok) {
    throw new Error(`请求失败：${res.status}`)
  }
  return res.json()
}
