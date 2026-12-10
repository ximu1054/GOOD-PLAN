import { useCallback, useState } from 'react'
import { useRemoteData } from '@/lib/useRemoteData'
import { fetchWeather, type WeatherData } from '@/lib/weatherApi'

const STORAGE_KEY = 'weather-city'

/** 固定 38 城清单：4 直辖市 + 26 省会 + 8 热门城市（home-weather design 6.4）；顺序即选项顺序。 */
const CITIES = [
  '北京', '上海', '天津', '重庆',
  '哈尔滨', '长春', '沈阳', '呼和浩特', '石家庄', '太原', '济南', '郑州', '西安', '兰州', '西宁',
  '乌鲁木齐', '拉萨', '成都', '贵阳', '昆明', '南宁', '长沙', '武汉', '南昌', '合肥', '南京',
  '杭州', '福州', '广州', '海口',
  '深圳', '苏州', '青岛', '大连', '厦门', '宁波', '无锡', '佛山',
]

const SELECT_CLASS = 'h-6 rounded-input border border-hairline bg-card px-1 text-label-sm text-muted outline-none'

/**
 * 品牌栏天气段（home-weather）：原生下拉框清单点选城市，localStorage 记住；
 * 加载中不渲染、失败下拉框重现（无错误文案）；点天气文字换城市或取消。
 * 选项弹层由系统渲染，页面内零浮层；壳不取数，本组件自取数。
 */
export function WeatherBadge() {
  const [city, setCity] = useState(() => localStorage.getItem(STORAGE_KEY) ?? '')
  const [editing, setEditing] = useState(false)
  const fetcher = useCallback(() => (city ? fetchWeather(city) : Promise.resolve(null)), [city])
  const { data, failed, loading } = useRemoteData<WeatherData | null>(fetcher)

  const sep = (
    <span className="font-mono text-mono-sm text-muted" aria-hidden="true"> · </span>
  )

  const select = (
    <select
      aria-label="选择城市"
      className={SELECT_CLASS}
      value={city}
      onChange={(e) => {
        const next = e.target.value
        if (!next) return
        localStorage.setItem(STORAGE_KEY, next)
        setCity(next)
        setEditing(false)
      }}
    >
      <option value="">设城市</option>
      {CITIES.map((c) => (
        <option key={c} value={c}>{c}</option>
      ))}
    </select>
  )

  if (editing) {
    return (
      <>
        {sep}
        {select}
        {data && (
          <button type="button" className="text-label-sm text-muted" onClick={() => setEditing(false)}>
            取消
          </button>
        )}
      </>
    )
  }
  if (!city) {
    return (<>{sep}{select}</>)
  }
  if (loading) {
    return null
  }
  if (failed || !data) {
    return (<>{sep}{select}</>)
  }
  return (
    <>
      {sep}
      <button
        type="button"
        className="whitespace-nowrap font-mono text-mono-sm text-muted tabular-nums"
        onClick={() => setEditing(true)}
      >
        {data.city} {data.condition} {data.temperature}°
      </button>
    </>
  )
}