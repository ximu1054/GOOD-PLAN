// 契约类型从后端 OpenAPI 生成（npm run gen:api → api-schema.d.ts），禁止手写后端字段
import type { components } from './api-schema'

export type TodayData = components['schemas']['TodayResponse']
type TodayView = components['schemas']['TodayView']
type BackfillResult = components['schemas']['BackfillResponse']

export async function getToday(): Promise<TodayData> {
  const res = await fetch('/api/home/today')
  if (!res.ok) {
    throw new Error(`请求失败：${res.status}`)
  }
  return res.json()
}

export async function checkIn(downgraded: boolean): Promise<TodayView> {
  const res = await fetch('/api/home/check-in', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ downgraded }),
  })
  if (res.status === 409) {
    // 后端在「没有进行中的目标」时返回 409，直接给可行动的提示
    throw new Error('还没有进行中的目标，先去创建一个')
  }
  if (!res.ok) {
    throw new Error('打卡失败，请重试')
  }
  return res.json()
}

export async function backfillCheckIn(date: string): Promise<BackfillResult> {
  let res: Response
  try {
    res = await fetch('/api/home/check-in/backfill', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ date }),
    })
  } catch {
    throw new Error('补签失败，请重试')
  }
  if (res.status === 409) {
    // 能点到补签格的都已经是「应打卡且未打卡的过去」，409 只可能是该日已被记上
    throw new Error('这天已经打过卡了，刷新后再试')
  }
  if (res.status === 400) {
    // 今天 / 未来 / 早于目标开始日都属于「这天不该补」，统一一句可行动提示
    throw new Error('这天不能补签，刷新后再试')
  }
  if (!res.ok) {
    throw new Error('补签失败，请重试')
  }
  return res.json()
}