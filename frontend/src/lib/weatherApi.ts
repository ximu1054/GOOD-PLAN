import type { components } from './api-schema'

export type WeatherData = components['schemas']['WeatherResponse']

/** 天气实况（home-weather）：类型只取自生成物；任何失败统一一句事实文案，组件据此静默/重现下拉框。 */
export async function fetchWeather(city: string): Promise<WeatherData> {
  let res: Response
  try {
    res = await fetch(`/api/home/weather?city=${encodeURIComponent(city)}`)
  } catch {
    throw new Error('天气暂时不可用')
  }
  if (!res.ok) {
    throw new Error('天气暂时不可用')
  }
  return res.json()
}