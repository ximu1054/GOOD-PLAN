import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { WeatherBadge } from './WeatherBadge'
import { fetchWeather } from '@/lib/weatherApi'

vi.mock('@/lib/weatherApi', () => ({
  fetchWeather: vi.fn(),
}))

const BEIJING = { city: '北京', condition: '阴', temperature: -4 }

describe('品牌栏天气段', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.clearAllMocks()
    vi.mocked(fetchWeather).mockResolvedValue(BEIJING)
  })

  it('无城市时渲染原生下拉框：占位项「设城市」+ 38 城选项，且不发请求', () => {
    render(<WeatherBadge />)
    const select = screen.getByRole('combobox')
    expect(select).toBeInTheDocument()
    expect(screen.getByRole('option', { name: '设城市' })).toBeInTheDocument()
    expect(screen.getAllByRole('option')).toHaveLength(39)
    expect(fetchWeather).not.toHaveBeenCalled()
  })

  it('选「北京」后写入 localStorage 并发起取数', async () => {
    render(<WeatherBadge />)
    fireEvent.change(screen.getByRole('combobox'), { target: { value: '北京' } })
    expect(localStorage.getItem('weather-city')).toBe('北京')
    await waitFor(() => expect(fetchWeather).toHaveBeenCalledWith('北京'))
  })

  it('成功渲染「北京 阴 -4°」格式文字按钮', async () => {
    localStorage.setItem('weather-city', '北京')
    render(<WeatherBadge />)
    expect(await screen.findByRole('button', { name: '北京 阴 -4°' })).toBeInTheDocument()
  })

  it('加载中不渲染天气段（无下拉框、无骨架、无文案）', () => {
    vi.mocked(fetchWeather).mockReturnValue(new Promise(() => {}))
    localStorage.setItem('weather-city', '北京')
    const { container } = render(<WeatherBadge />)
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
    expect(container.textContent).toBe('')
  })

  it('失败时下拉框重现且预选当前城市，无错误文案', async () => {
    vi.mocked(fetchWeather).mockRejectedValue(new Error('天气暂时不可用'))
    localStorage.setItem('weather-city', '北京')
    render(<WeatherBadge />)
    const select = await screen.findByRole('combobox')
    expect(select).toHaveValue('北京')
    expect(screen.queryByText('天气暂时不可用')).not.toBeInTheDocument()
    expect(screen.queryByText('加载失败，请稍后重试')).not.toBeInTheDocument()
  })

  it('点击天气文字回到下拉框（预选）+「取消」按钮', async () => {
    localStorage.setItem('weather-city', '北京')
    render(<WeatherBadge />)
    fireEvent.click(await screen.findByRole('button', { name: '北京 阴 -4°' }))
    expect(screen.getByRole('combobox')).toHaveValue('北京')
    expect(screen.getByRole('button', { name: '取消' })).toBeInTheDocument()
  })

  it('换城市态选新城市后更新显示并写 localStorage', async () => {
    vi.mocked(fetchWeather).mockImplementation(async (city: string) => ({
      city,
      condition: '晴',
      temperature: 3,
    }))
    localStorage.setItem('weather-city', '北京')
    render(<WeatherBadge />)
    fireEvent.click(await screen.findByRole('button', { name: '北京 晴 3°' }))
    fireEvent.change(screen.getByRole('combobox'), { target: { value: '上海' } })
    expect(await screen.findByRole('button', { name: '上海 晴 3°' })).toBeInTheDocument()
    expect(localStorage.getItem('weather-city')).toBe('上海')
  })

  it('点「取消」回天气文字且 localStorage 不变', async () => {
    localStorage.setItem('weather-city', '北京')
    render(<WeatherBadge />)
    fireEvent.click(await screen.findByRole('button', { name: '北京 阴 -4°' }))
    fireEvent.click(screen.getByRole('button', { name: '取消' }))
    expect(screen.getByRole('button', { name: '北京 阴 -4°' })).toBeInTheDocument()
    expect(localStorage.getItem('weather-city')).toBe('北京')
  })

  it('重挂载后读 localStorage 直接取数', async () => {
    localStorage.setItem('weather-city', '北京')
    render(<WeatherBadge />)
    await waitFor(() => expect(fetchWeather).toHaveBeenCalledWith('北京'))
  })

  it('选占位项空值不发请求', () => {
    render(<WeatherBadge />)
    fireEvent.change(screen.getByRole('combobox'), { target: { value: '' } })
    expect(fetchWeather).not.toHaveBeenCalled()
  })
})