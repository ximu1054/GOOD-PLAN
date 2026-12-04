import { describe, it, expect, vi, afterEach } from 'vitest'
import { getRejoin, type RejoinData } from './rejoinApi'

const rejoin: RejoinData = {
  broken: true,
  missedDays: 3,
  lastCheckInDate: '2026-12-13',
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('rejoinApi', () => {
  it('请求 /api/home/rejoin', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => rejoin })
    vi.stubGlobal('fetch', fetchMock)
    await getRejoin()
    expect(fetchMock).toHaveBeenCalledWith('/api/home/rejoin')
  })

  it('按契约解析响应', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => rejoin }))
    await expect(getRejoin()).resolves.toEqual(rejoin)
  })

  it('非 2xx 响应抛错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(getRejoin()).rejects.toThrow()
  })
})
