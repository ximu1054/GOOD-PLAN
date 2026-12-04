import type { components } from './api-schema'

export type GoalData = components['schemas']['GoalResponse']
export type GoalsData = components['schemas']['GoalsResponse']
export type GoalPayload = components['schemas']['GoalCreateRequest']
export type GoalCheckupData = components['schemas']['GoalCheckupResponse']

const JSON_HEADERS = { 'Content-Type': 'application/json' }

async function request(url: string, fallback: string, init?: RequestInit): Promise<Response> {
  try {
    return init ? await fetch(url, init) : await fetch(url)
  } catch {
    throw new Error(fallback)
  }
}

export async function getGoals(): Promise<GoalsData> {
  const res = await request('/api/home/goals', '加载失败，请稍后重试')
  if (!res.ok) {
    throw new Error('加载失败，请稍后重试')
  }
  return res.json()
}

export async function checkupGoal(payload: GoalPayload): Promise<GoalCheckupData> {
  const res = await request('/api/home/goals/checkup', '提交失败，请重试', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify(payload),
  })
  if (!res.ok) {
    throw new Error('提交失败，请重试')
  }
  return res.json()
}

export async function createGoal(payload: GoalPayload): Promise<GoalData> {
  const res = await request('/api/home/goals', '提交失败，请重试', {
    method: 'POST',
    headers: JSON_HEADERS,
    body: JSON.stringify(payload),
  })
  if (res.status === 409) {
    throw new Error('已有进行中目标，请先归档')
  }
  if (!res.ok) {
    throw new Error('提交失败，请重试')
  }
  return res.json()
}

export async function archiveGoal(id: number): Promise<GoalData> {
  const res = await request(`/api/home/goals/${id}/archive`, '归档失败，请重试', {
    method: 'PUT',
  })
  if (res.status === 409) {
    // 后端归档语义为「目标不存在或已归档」，合为一句可行动的提示
    throw new Error('目标已归档或不存在，刷新后再试')
  }
  if (!res.ok) {
    throw new Error('归档失败，请重试')
  }
  return res.json()
}
