import { describe, it, expect, vi, afterEach } from 'vitest'
import { getToday, checkIn, backfillCheckIn, type TodayData } from './todayApi'

const data: TodayData = {
  goal: { title: '每天背单词', anchor: '吃完早饭' },
  today: { checkedIn: false, downgraded: false },
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('todayApi', () => {
  it('请求 /api/home/today', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => data })
    vi.stubGlobal('fetch', fetchMock)
    await getToday()
    expect(fetchMock).toHaveBeenCalledWith('/api/home/today')
  })

  it('按契约解析响应', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => data }))
    await expect(getToday()).resolves.toEqual(data)
  })

  it('非 2xx 响应抛错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(getToday()).rejects.toThrow()
  })
})

describe('checkIn', () => {
  it('POST /api/home/check-in 并携带降级标记', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => ({ checkedIn: true, downgraded: true }) })
    vi.stubGlobal('fetch', fetchMock)
    await checkIn(true)
    expect(fetchMock).toHaveBeenCalledWith('/api/home/check-in', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ downgraded: true }),
    })
  })

  it('解析今日状态响应', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => ({ checkedIn: true, downgraded: false }) }))
    await expect(checkIn(false)).resolves.toEqual({ checkedIn: true, downgraded: false })
  })

  it('409 抛还没有进行中的目标文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 409 }))
    await expect(checkIn(false)).rejects.toThrow('还没有进行中的目标，先去创建一个')
  })

  it('其他非 2xx 抛打卡失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(checkIn(false)).rejects.toThrow('打卡失败，请重试')
  })
})

describe('backfillCheckIn', () => {
  it('POST /api/home/check-in/backfill 并携带要补的日期', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({ date: '2026-12-02', backfilled: true }),
    })
    vi.stubGlobal('fetch', fetchMock)
    await backfillCheckIn('2026-12-02')
    expect(fetchMock).toHaveBeenCalledWith('/api/home/check-in/backfill', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ date: '2026-12-02' }),
    })
  })

  it('解析补签响应', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({ date: '2026-12-02', backfilled: true }),
    }))
    await expect(backfillCheckIn('2026-12-02')).resolves.toEqual({ date: '2026-12-02', backfilled: true })
  })

  it('409 抛这天已经打过卡的文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 409 }))
    await expect(backfillCheckIn('2026-12-02')).rejects.toThrow('这天已经打过卡了，刷新后再试')
  })

  it('400 抛不能补签的文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 400 }))
    await expect(backfillCheckIn('2026-12-02')).rejects.toThrow('这天不能补签，刷新后再试')
  })

  it('网络失败抛补签失败文案', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    await expect(backfillCheckIn('2026-12-02')).rejects.toThrow('补签失败，请重试')
  })
})