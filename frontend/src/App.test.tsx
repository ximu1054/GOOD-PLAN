import { render, screen, fireEvent, within, waitFor } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import App from './App'
import { withScrollGeometry } from './testHelpers'
import { getToday, checkIn } from '@/lib/todayApi'
import { getStats, getProgress, type ProgressData } from '@/lib/progressApi'
import { getGoals } from '@/lib/goalsApi'
import { getReview } from '@/lib/reviewApi'
import { askAssistant } from '@/lib/assistantApi'
import { fetchWeather } from '@/lib/weatherApi'

vi.mock('@/lib/todayApi', () => ({ getToday: vi.fn(), checkIn: vi.fn() }))
vi.mock('@/lib/progressApi', () => ({ getStats: vi.fn(), getProgress: vi.fn() }))
vi.mock('@/lib/goalsApi', () => ({
  getGoals: vi.fn(),
  checkupGoal: vi.fn(),
  createGoal: vi.fn(),
  archiveGoal: vi.fn(),
}))
vi.mock('@/lib/reviewApi', () => ({ getReview: vi.fn() }))
vi.mock('@/lib/assistantApi', () => ({ askAssistant: vi.fn() }))
vi.mock('@/lib/weatherApi', () => ({ fetchWeather: vi.fn() }))

const progress: ProgressData = {
  month: {
    month: '2026-12',
    ratePercent: 50,
    checkedDays: 1,
    dueDays: 2,
    days: [
      { date: '2026-12-14', due: true, checkedIn: true, backfilled: false },
      { date: '2026-12-15', due: true, checkedIn: false, backfilled: false },
    ],
  },
  trend: [{ weekStart: '2026-12-14', ratePercent: 50, checkedDays: 1, dueDays: 2 }],
}

describe('首页壳与底部导航', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getToday).mockResolvedValue({
      goal: { title: '每天背单词', anchor: '吃完早饭' },
      today: { checkedIn: false, downgraded: false },
    })
    vi.mocked(getStats).mockResolvedValue({ ratePercent: 0, checkedDays: 0, dueDays: 0, days: [] })
    vi.mocked(getProgress).mockResolvedValue(progress)
    vi.mocked(getGoals).mockResolvedValue({
      activeGoal: {
        id: 1,
        title: '每天背单词',
        description: '用碎片时间背单词',
        miniAction: '背 5 个单词',
        anchor: '吃完早饭',
        status: 'active',
        createdAt: '2026-12-01T08:00:00',
        archivedAt: null,
      },
      archivedGoals: [],
    })
    vi.mocked(getReview).mockResolvedValue({ weeks: [] })
    localStorage.clear()
    vi.mocked(fetchWeather).mockResolvedValue({ city: '北京', condition: '阴', temperature: -4 })
  })

  it('打开应用默认选中今日 tab 并展示今日焦点区', async () => {
    render(<App />)
    expect(screen.getByRole('button', { name: '今日' })).toHaveAttribute('aria-current', 'page')
    expect(await screen.findByText('今天完成了吗？')).toBeInTheDocument()
  })

  it('无目标时点击去创建目标切换到目标 tab', async () => {
    vi.mocked(getToday).mockResolvedValue({
      goal: null,
      today: { checkedIn: false, downgraded: false },
    })
    vi.mocked(getGoals).mockResolvedValue({ activeGoal: null, archivedGoals: [] })
    render(<App />)
    fireEvent.click(await screen.findByRole('button', { name: '去创建目标' }))
    expect(await screen.findByText('创建一个目标')).toBeInTheDocument()
    expect(screen.queryByText('目标功能即将上线')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '目标' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('button', { name: '今日' })).not.toHaveAttribute('aria-current')
  })

  it('点击进度展示进度完整页并更新导航选中态', async () => {
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '进度' }))
    expect(await screen.findByText('本月完成率')).toBeInTheDocument()
    expect(screen.queryByText('进度功能即将上线')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '进度' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('button', { name: '今日' })).not.toHaveAttribute('aria-current')
    expect(getProgress).toHaveBeenCalled()
  })

  it('进度页空态点去创建目标切到目标 tab', async () => {
    vi.mocked(getProgress).mockResolvedValue({
      month: { month: '2026-12', ratePercent: 0, checkedDays: 0, dueDays: 0, days: [] },
      trend: [],
    })
    vi.mocked(getGoals).mockResolvedValue({ activeGoal: null, archivedGoals: [] })
    render(<App />)

    fireEvent.click(screen.getByRole('button', { name: '进度' }))
    fireEvent.click(await screen.findByRole('button', { name: '去创建目标' }))

    expect(await screen.findByText('创建一个目标')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '目标' })).toHaveAttribute('aria-current', 'page')
  })

  it('点击目标切换到目标面板并更新导航选中态', async () => {
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '目标' }))
    expect(await screen.findByText('当前目标')).toBeInTheDocument()
    expect(screen.queryByText('目标功能即将上线')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '目标' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('button', { name: '今日' })).not.toHaveAttribute('aria-current')
    expect(screen.getByText('归队')).toBeInTheDocument()
    expect(screen.getByRole('navigation')).toBeInTheDocument()
  })

  it('页面不再出现旧定位文案', () => {
    render(<App />)
    expect(screen.queryByText(/跨境电商/)).not.toBeInTheDocument()
  })

  it('品牌栏展示归队与当前日期', () => {
    render(<App />)
    const brand = screen.getByText('归队')
    expect(brand).toBeInTheDocument()
    expect(brand.className).toMatch(/text-card-title/)
    expect(brand.className).not.toMatch(/text-hero/)
    const date = screen.getByText(/\d+月\d+日 · 周[一二三四五六日]/)
    expect(date).toBeInTheDocument()
    expect(date.className).toMatch(/text-muted/)
    expect(date.className).not.toMatch(/bg-card/)
    expect(date.className).not.toMatch(/shadow-card/)
  })

  it('底部导航五个入口各带图标', () => {
    render(<App />)
    const nav = screen.getByRole('navigation')
    expect(nav.querySelectorAll('svg')).toHaveLength(5)
  })

  it('底部导航为浮动胶囊 dock', () => {
    render(<App />)
    const nav = screen.getByRole('navigation')
    expect(nav.className).toMatch(/bottom-4/)
    const dock = nav.firstElementChild as HTMLElement
    expect(dock.className).toMatch(/rounded-pill/)
    expect(dock.className).toMatch(/shadow-dock/)
    expect(dock.className).toMatch(/bg-card/)
  })

  it('进度 tab 下品牌栏与底部导航保持可见', () => {
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '进度' }))
    expect(screen.getByText('归队')).toBeInTheDocument()
    expect(screen.getByRole('navigation')).toBeInTheDocument()
  })

  it('复盘入口展示周报面板并选中', async () => {
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '复盘' }))
    expect(await screen.findByText('还没有可复盘的完整一周')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '复盘' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('button', { name: '今日' })).not.toHaveAttribute('aria-current')
  })

  it('切到进度或目标不调 getReview', async () => {
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '进度' }))
    fireEvent.click(screen.getByRole('button', { name: '目标' }))
    expect(getReview).not.toHaveBeenCalled()
  })

  it('点击助手展示对话面板并更新选中态', async () => {
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '助手' }))
    expect(await screen.findByLabelText('想问的内容')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '助手' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('button', { name: '今日' })).not.toHaveAttribute('aria-current')
  })

  /**
   * 审查 A3：滚动类用例都自己造 `<main>`，真实壳的容器一旦换标签或被再套一层滚动容器，
   * 面板里的 `closest('main')` 会静默拿到 null，跟随整体失效而全量测试仍绿。
   * 本条走真实壳：切到助手、发一句，断真实 `main` 被推到底。
   */
  it('真实壳的内容容器就是面板用来跟随的滚动容器', async () => {
    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk('好的，那就先从最小的一步开始。')
      return { planOffer: false }
    })
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '助手' }))
    const input = await screen.findByLabelText('想问的内容')
    const main = document.querySelector('main') as HTMLElement
    expect(main).not.toBeNull()
    const geo = withScrollGeometry(main, 2000)

    fireEvent.change(input, { target: { value: '有没有复盘经验' } })
    fireEvent.click(screen.getByRole('button', { name: '发送' }))

    await waitFor(() => expect(geo.scrollTop()).toBe(geo.maxScroll()))
  })

  it('切到助手面板本身不发对话请求（壳不取数）', async () => {
    render(<App />)
    fireEvent.click(screen.getByRole('button', { name: '进度' }))
    fireEvent.click(screen.getByRole('button', { name: '目标' }))
    fireEvent.click(screen.getByRole('button', { name: '复盘' }))
    fireEvent.click(screen.getByRole('button', { name: '助手' }))
    await screen.findByLabelText('想问的内容')
    expect(askAssistant).not.toHaveBeenCalled()
  })

  it('底部导航无同伴入口与即将上线文案', () => {
    render(<App />)
    const nav = screen.getByRole('navigation')
    expect(within(nav).queryByRole('button', { name: '同伴' })).not.toBeInTheDocument()
    expect(nav.textContent).not.toMatch(/即将上线/)
  })

  it('未选中导航入口为弱化色而非透明度弱化', () => {
    render(<App />)
    const nav = screen.getByRole('navigation')
    // 默认选中「今日」，取未选中的「复盘」入口断言弱化态
    const review = within(nav).getByRole('button', { name: /复盘/ })
    expect(review.className).toMatch(/text-muted/)
    // 不允许非 disabled 前缀的透明度弱化（如 opacity-[.55]）
    const opacityTokens = review.className
      .split(/\s+/)
      .filter((c) => c.startsWith('opacity-'))
    expect(opacityTokens).toEqual([])
  })

  it('打卡成功后切换 tab 再切回，完成态保持', async () => {
    vi.mocked(getToday)
      .mockResolvedValueOnce({
        goal: { title: '每天背单词', anchor: '吃完早饭' },
        today: { checkedIn: false, downgraded: false },
      })
      .mockResolvedValue({
        goal: { title: '每天背单词', anchor: '吃完早饭' },
        today: { checkedIn: true, downgraded: false },
      })
    vi.mocked(checkIn).mockResolvedValue({ checkedIn: true, downgraded: false })
    render(<App />)
    fireEvent.click(await screen.findByRole('button', { name: '今天完成了' }))
    await screen.findByText('今日已完成')
    fireEvent.click(screen.getByRole('button', { name: '进度' }))
    expect(await screen.findByText('本月完成率')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '今日' }))
    expect(await screen.findByText('今日已完成')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '今天完成了' })).not.toBeInTheDocument()
    expect(getToday).toHaveBeenCalledTimes(2)
  })

  // ---- T9：品牌栏天气段集成（home-weather / homepage-shell delta） ----

  it('header 日期旁渲染天气段', async () => {
    localStorage.setItem('weather-city', '北京')
    render(<App />)
    const header = document.querySelector('header') as HTMLElement
    expect(await within(header).findByRole('button', { name: '北京 阴 -4°' })).toBeInTheDocument()
  })

  it('切换五个 tab 天气取数只发生一次（壳不取数）', async () => {
    localStorage.setItem('weather-city', '北京')
    render(<App />)
    await screen.findByRole('button', { name: '北京 阴 -4°' })
    for (const tab of ['进度', '目标', '复盘', '助手', '今日']) {
      fireEvent.click(screen.getByRole('button', { name: tab }))
    }
    expect(fetchWeather).toHaveBeenCalledTimes(1)
  })

  it('无城市时品牌栏为日期 + 设城市下拉框', async () => {
    render(<App />)
    const header = document.querySelector('header') as HTMLElement
    expect(await within(header).findByRole('combobox')).toBeInTheDocument()
    expect(within(header).getByRole('option', { name: '设城市' })).toBeInTheDocument()
    expect(fetchWeather).not.toHaveBeenCalled()
  })

  it('品牌栏整行 whitespace-nowrap（320px 不折行的结构保障）', () => {
    render(<App />)
    const header = document.querySelector('header') as HTMLElement
    expect(header.className).toMatch(/whitespace-nowrap/)
  })
})