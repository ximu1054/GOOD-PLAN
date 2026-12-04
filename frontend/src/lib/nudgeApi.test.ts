import { describe, it, expect, vi, afterEach } from 'vitest'
import { getNudge, dismissNudge, setNudgeEnabled, type NudgeData } from './nudgeApi'

const nudge: NudgeData = {
  enabled: true,
  nudge: { content: '最近节奏有点低谷——明天只做最小版就好：背 5 个单词', ruleHit: 'recent_low' },
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('nudgeApi', () => {
  it('请求 /api/home/nudge', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => nudge })
    vi.stubGlobal('fetch', fetchMock)
    await getNudge()
    expect(fetchMock).toHaveBeenCalledWith('/api/home/nudge')
  })

  it('按契约解析响应', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => nudge }))
    await expect(getNudge()).resolves.toEqual(nudge)
  })

  it('取数非 2xx 响应抛错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(getNudge()).rejects.toThrow()
  })

  it('dismiss 以 PUT 请求 /api/home/nudge/dismiss', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true })
    vi.stubGlobal('fetch', fetchMock)
    await dismissNudge()
    expect(fetchMock).toHaveBeenCalledWith('/api/home/nudge/dismiss', expect.objectContaining({ method: 'PUT' }))
  })

  it('dismiss 非 2xx 响应抛错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(dismissNudge()).rejects.toThrow()
  })

  it('settings 以 PUT 请求 /api/home/nudge/settings 并携带 enabled', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true })
    vi.stubGlobal('fetch', fetchMock)
    await setNudgeEnabled(false)
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/home/nudge/settings',
      expect.objectContaining({
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ enabled: false }),
      }),
    )
  })

  it('settings 非 2xx 响应抛错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500 }))
    await expect(setNudgeEnabled(true)).rejects.toThrow()
  })
})
