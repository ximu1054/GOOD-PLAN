import { describe, it, expect, vi, afterEach } from 'vitest'
import {
  getGoals,
  checkupGoal,
  createGoal,
  archiveGoal,
  type GoalData,
  type GoalsData,
  type GoalPayload,
} from './goalsApi'

const activeGoal: GoalData = {
  id: 1,
  title: '每天背单词',
  description: '每天背单词',
  miniAction: '背 5 个单词',
  anchor: '吃完早饭',
  status: 'active',
  createdAt: '2026-12-01T08:00:00',
  archivedAt: null,
}

const goals: GoalsData = { activeGoal, archivedGoals: [] }

const payload: GoalPayload = {
  title: '每天背单词',
  description: null,
  miniAction: '背 5 个单词',
  anchor: '吃完早饭',
}

function ok(body: unknown) {
  return { ok: true, status: 200, json: async () => body }
}

function fail(status: number) {
  return { ok: false, status, json: async () => ({}) }
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('goalsApi', () => {
  it('getGoals 请求 /api/home/goals', async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok(goals))
    vi.stubGlobal('fetch', fetchMock)

    await expect(getGoals()).resolves.toEqual(goals)
    expect(fetchMock).toHaveBeenCalledWith('/api/home/goals')
  })

  it('getGoals 非 2xx 抛加载失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(500)))
    await expect(getGoals()).rejects.toThrow('加载失败，请稍后重试')
  })

  it('getGoals 网络异常抛加载失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('network')))
    await expect(getGoals()).rejects.toThrow('加载失败，请稍后重试')
  })

  it('checkupGoal 以 POST 提交四个字段', async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok({ warnings: [] }))
    vi.stubGlobal('fetch', fetchMock)

    await checkupGoal(payload)

    expect(fetchMock).toHaveBeenCalledWith('/api/home/goals/checkup', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    })
  })

  it('checkupGoal 非 2xx 抛提交失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(500)))
    await expect(checkupGoal(payload)).rejects.toThrow('提交失败，请重试')
  })

  it('createGoal 以 POST 创建并返回目标', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ...ok(activeGoal), status: 201 })
    vi.stubGlobal('fetch', fetchMock)

    await expect(createGoal(payload)).resolves.toEqual(activeGoal)
    expect(fetchMock).toHaveBeenCalledWith('/api/home/goals', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    })
  })

  it('createGoal 409 抛已有进行中目标文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(409)))
    await expect(createGoal(payload)).rejects.toThrow('已有进行中目标，请先归档')
  })

  it('createGoal 其他非 2xx 抛提交失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(400)))
    await expect(createGoal(payload)).rejects.toThrow('提交失败，请重试')
  })

  it('archiveGoal 以 PUT 归档指定目标', async () => {
    const archived: GoalData = {
      ...activeGoal,
      status: 'archived',
      archivedAt: '2026-12-04T10:00:00',
    }
    const fetchMock = vi.fn().mockResolvedValue(ok(archived))
    vi.stubGlobal('fetch', fetchMock)

    await expect(archiveGoal(1)).resolves.toEqual(archived)
    expect(fetchMock).toHaveBeenCalledWith('/api/home/goals/1/archive', { method: 'PUT' })
  })

  it('archiveGoal 409 抛目标已归档或不存在文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(409)))
    await expect(archiveGoal(1)).rejects.toThrow('目标已归档或不存在，刷新后再试')
  })

  it('archiveGoal 其他非 2xx 抛归档失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(500)))
    await expect(archiveGoal(1)).rejects.toThrow('归档失败，请重试')
  })
})
