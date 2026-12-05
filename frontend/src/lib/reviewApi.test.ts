import { describe, it, expect, vi, afterEach } from 'vitest'
import { getReview, type ReviewData } from './reviewApi'

const mockData: ReviewData = {
  weeks: [
    {
      weekStart: '2026-11-23',
      weekEnd: '2026-11-29',
      whatHappened: '打卡 4 / 7 天',
      possibleWhy: '本周有 2 天是事后补上的，当天可能顾不上记',
      tryNext: '把打卡挪到当天必然发生的那件事之后，减少回头补的情况',
      ruleHit: 'mostly_backfill',
    },
  ],
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('reviewApi', () => {
  it('默认请求 /api/home/review?weeks=8', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => mockData })
    vi.stubGlobal('fetch', fetchMock)
    await getReview()
    expect(fetchMock).toHaveBeenCalledWith('/api/home/review?weeks=8')
  })

  it('按契约解析响应', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => mockData }))
    await expect(getReview()).resolves.toEqual(mockData)
  })

  it('getReview(4) 请求 4 周', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => mockData })
    vi.stubGlobal('fetch', fetchMock)
    await getReview(4)
    expect(fetchMock).toHaveBeenCalledWith('/api/home/review?weeks=4')
  })

  it('非 2xx 响应抛「加载失败，请稍后重试」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(getReview()).rejects.toThrow('加载失败，请稍后重试')
  })

  it('网络异常抛「加载失败，请稍后重试」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    await expect(getReview()).rejects.toThrow('加载失败，请稍后重试')
  })
})
