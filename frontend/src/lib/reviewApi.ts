import type { components } from './api-schema'

export type ReviewData = components['schemas']['ReviewResponse']
export type ReviewWeek = components['schemas']['ReviewWeekView']

export async function getReview(weeks = 8): Promise<ReviewData> {
  try {
    const res = await fetch(`/api/home/review?weeks=${weeks}`)
    if (!res.ok) throw new Error('加载失败，请稍后重试')
    return await res.json()
  } catch {
    throw new Error('加载失败，请稍后重试')
  }
}
