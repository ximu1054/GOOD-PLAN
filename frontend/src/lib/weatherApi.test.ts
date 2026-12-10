import { afterEach, describe, expect, it, vi } from 'vitest'

import { fetchWeather } from './weatherApi'

const mockData = { city: '北京', condition: '阴', temperature: -4 }

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('weatherApi', () => {
  it('请求相对路径且中文城市名 encodeURIComponent', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, json: async () => mockData })
    vi.stubGlobal('fetch', fetchMock)

    await fetchWeather('北京')

    expect(fetchMock).toHaveBeenCalledWith('/api/home/weather?city=%E5%8C%97%E4%BA%AC')
  })

  it('200 按契约解析三字段', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => mockData }))
    await expect(fetchWeather('北京')).resolves.toEqual(mockData)
  })

  it('404 抛「天气暂时不可用」（清单点选无专用文案）', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 404 }))
    await expect(fetchWeather('北京')).rejects.toThrow('天气暂时不可用')
  })

  it('503 抛「天气暂时不可用」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 503 }))
    await expect(fetchWeather('北京')).rejects.toThrow('天气暂时不可用')
  })

  it('网络异常抛「天气暂时不可用」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    await expect(fetchWeather('北京')).rejects.toThrow('天气暂时不可用')
  })
})