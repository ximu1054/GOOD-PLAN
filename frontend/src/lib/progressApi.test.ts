import { describe, it, expect, vi, afterEach } from 'vitest'
import { getStats, getProgress, type StatsData, type ProgressData } from './progressApi'

const stats: StatsData = {
  ratePercent: 67,
  checkedDays: 4,
  dueDays: 6,
  days: [
    { date: '2026-12-10', checkedIn: true, backfilled: false },
    { date: '2026-12-11', checkedIn: false, backfilled: false },
  ],
}

afterEach(() => {
  vi.unstubAllGlobals()
})

const progress: ProgressData = {
  month: {
    month: '2026-12',
    ratePercent: 67,
    checkedDays: 4,
    dueDays: 6,
    days: [{ date: '2026-12-10', due: true, checkedIn: true, backfilled: false }],
  },
  trend: [{ weekStart: '2026-12-14', ratePercent: 50, checkedDays: 1, dueDays: 2 }],
}

describe('progressApi', () => {
  it('请求 /api/home/stats', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => stats })
    vi.stubGlobal('fetch', fetchMock)
    await getStats()
    expect(fetchMock).toHaveBeenCalledWith('/api/home/stats')
  })

  it('按契约解析响应', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => stats }))
    await expect(getStats()).resolves.toEqual(stats)
  })

  it('非 2xx 响应抛错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(getStats()).rejects.toThrow()
  })

  it('getProgress 默认请求 /api/home/progress?weeks=8', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => progress })
    vi.stubGlobal('fetch', fetchMock)
    await expect(getProgress()).resolves.toEqual(progress)
    expect(fetchMock).toHaveBeenCalledWith('/api/home/progress?weeks=8')
  })

  it('getProgress(12) 请求 12 周', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => progress })
    vi.stubGlobal('fetch', fetchMock)
    await getProgress(12)
    expect(fetchMock).toHaveBeenCalledWith('/api/home/progress?weeks=12')
  })

  it('getProgress 非 2xx 响应抛错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(getProgress()).rejects.toThrow()
  })
})
