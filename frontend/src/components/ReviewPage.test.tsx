import { render, screen, fireEvent } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { ReviewPage } from './ReviewPage'
import { getReview, type ReviewData } from '@/lib/reviewApi'

vi.mock('@/lib/reviewApi', () => ({ getReview: vi.fn() }))

const weekA = {
  weekStart: '2026-11-23',
  weekEnd: '2026-11-29',
  whatHappened: '打卡 4 / 7 天',
  possibleWhy: '本周有 2 天是事后补上的，当天可能顾不上记',
  tryNext: '把打卡挪到当天必然发生的那件事之后，减少回头补的情况',
  ruleHit: 'mostly_backfill',
}
const weekB = {
  weekStart: '2026-11-16',
  weekEnd: '2026-11-22',
  whatHappened: '打卡 3 / 7 天',
  possibleWhy: '本周只打卡了 3 天，任务量可能还是偏重',
  tryNext: '把每天的任务降到 15 秒能完成的最小动作，先保住节奏。本周完成率 43%，比想象中低，先从最容易的一天恢复',
  ruleHit: 'low_attendance',
}
const weekC = {
  weekStart: '2026-11-09',
  weekEnd: '2026-11-15',
  whatHappened: '打卡 6 / 7 天',
  possibleWhy: '节奏平稳，没看出特别的模式',
  tryNext: '保持现在的安排就行，不用加量',
  ruleHit: 'steady',
}

const multiWeek: ReviewData = { weeks: [weekA, weekB, weekC] }
const singleWeek: ReviewData = { weeks: [weekA] }
const emptyWeek: ReviewData = { weeks: [] }

describe('ReviewPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getReview).mockResolvedValue(multiWeek)
  })

  it('P1 首屏加载展示 1 块骨架且无真实文案', () => {
    vi.mocked(getReview).mockReturnValue(new Promise<ReviewData>(() => {}))
    render(<ReviewPage onGoToToday={() => {}} />)
    expect(screen.getAllByTestId('block-skeleton')).toHaveLength(1)
    expect(screen.queryByText('打卡 4 / 7 天')).not.toBeInTheDocument()
  })

  it('P4 取数失败展示失败块与重试按钮', async () => {
    vi.mocked(getReview).mockRejectedValue(new Error('网络错误'))
    render(<ReviewPage onGoToToday={() => {}} />)
    expect(await screen.findByText('加载失败，请稍后重试')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '重试' })).toBeInTheDocument()
  })

  it('P5 点重试后按钮变「重试中…」并禁用', async () => {
    vi.mocked(getReview).mockRejectedValueOnce(new Error('网络错误'))
    render(<ReviewPage onGoToToday={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '重试' }))
    expect(await screen.findByRole('button', { name: '重试中…' })).toBeDisabled()
  })

  it('P7 重试仍失败回到失败块并可再次重试', async () => {
    vi.mocked(getReview)
      .mockRejectedValueOnce(new Error('网络错误'))
      .mockRejectedValueOnce(new Error('网络错误'))
      .mockResolvedValue(multiWeek)
    render(<ReviewPage onGoToToday={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '重试' }))
    expect(await screen.findByRole('button', { name: '重试' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    expect(await screen.findByText('打卡 4 / 7 天')).toBeInTheDocument()
  })

  it('P3 空态展示中性文案与「去今日打卡」并触发回调', async () => {
    vi.mocked(getReview).mockResolvedValue(emptyWeek)
    const onGoToToday = vi.fn()
    render(<ReviewPage onGoToToday={onGoToToday} />)
    expect(await screen.findByText('还没有可复盘的完整一周')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '去今日打卡' }))
    expect(onGoToToday).toHaveBeenCalledTimes(1)
  })

  it('P2 卡内结构：周区间行 + 三个浅底行块 + 三行字段原样渲染', async () => {
    render(<ReviewPage onGoToToday={() => {}} />)
    expect(await screen.findByText('11月23日–11月29日 · 上周')).toBeInTheDocument()
    expect(screen.getByText('本周')).toBeInTheDocument()
    expect(screen.getByText('可能为什么')).toBeInTheDocument()
    expect(screen.getByText('下周试一个')).toBeInTheDocument()
    expect(screen.getByText('打卡 4 / 7 天')).toBeInTheDocument()
    expect(
      screen.getByText('本周有 2 天是事后补上的，当天可能顾不上记'),
    ).toBeInTheDocument()
    expect(
      screen.getByText('把打卡挪到当天必然发生的那件事之后，减少回头补的情况'),
    ).toBeInTheDocument()
  })

  it('R5 两句 tryNext 原样渲染、前端不拼接', async () => {
    vi.mocked(getReview).mockResolvedValue({ weeks: [weekB] })
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 3 / 7 天')
    const tryBlock = screen.getByText(weekB.tryNext)
    expect(tryBlock).toBeInTheDocument()
  })

  it('B1 最新周（N≥2）展示「查看上一周」、不展示「返回最新」', async () => {
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    expect(screen.getByRole('button', { name: '查看上一周' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '返回最新' })).not.toBeInTheDocument()
  })

  it('B2 唯一一周不展示任何翻阅按钮', async () => {
    vi.mocked(getReview).mockResolvedValue(singleWeek)
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    expect(screen.queryByRole('button', { name: '查看上一周' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '返回最新' })).not.toBeInTheDocument()
  })

  it('B3 翻阅中同时展示「查看上一周」与「返回最新」且周区间为「前 N 周」', async () => {
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    expect(screen.getByText('打卡 3 / 7 天')).toBeInTheDocument()
    expect(screen.getByText('11月16日–11月22日 · 前 2 周')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '查看上一周' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '返回最新' })).toBeInTheDocument()
  })

  it('B4 翻到底不展示「查看上一周」但展示「返回最新」', async () => {
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    expect(screen.getByText('打卡 6 / 7 天')).toBeInTheDocument()
    expect(screen.getByText('11月9日–11月15日 · 前 3 周')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '查看上一周' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '返回最新' })).toBeInTheDocument()
  })

  it('B4 边界：恰好 2 周时翻到最老一周只剩「返回最新」', async () => {
    vi.mocked(getReview).mockResolvedValue({ weeks: [weekA, weekB] })
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    expect(screen.getByText('打卡 3 / 7 天')).toBeInTheDocument()
    expect(screen.getByText('11月16日–11月22日 · 前 2 周')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '查看上一周' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '返回最新' })).toBeInTheDocument()
  })

  it('B5 点「返回最新」回到最新周', async () => {
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    fireEvent.click(screen.getByRole('button', { name: '返回最新' }))
    expect(screen.getByText('打卡 4 / 7 天')).toBeInTheDocument()
    expect(screen.getByText('11月23日–11月29日 · 上周')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '返回最新' })).not.toBeInTheDocument()
  })

  it('翻阅切换不发二次请求', async () => {
    render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    fireEvent.click(screen.getByRole('button', { name: '返回最新' }))
    expect(getReview).toHaveBeenCalledTimes(1)
  })

  it('周定位行只用既有字阶（text-label-sm + text-muted）', async () => {
    render(<ReviewPage onGoToToday={() => {}} />)
    const label = await screen.findByText('11月23日–11月29日 · 上周')
    expect(label.className).toMatch(/text-label-sm/)
    expect(label.className).toMatch(/text-muted/)
  })

  it('ruleHit 与连续/坚持/加油字样均不展示', async () => {
    const { container } = render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    // 翻阅一遍全部周，让三张卡的文案都进入 DOM
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    fireEvent.click(screen.getByRole('button', { name: '查看上一周' }))
    expect(container.textContent).not.toMatch(/mostly_backfill|low_attendance|steady/)
    expect(container.textContent).not.toMatch(/连续|坚持|加油/)
  })

  it('页面文本不含「漏」字', async () => {
    const { container } = render(<ReviewPage onGoToToday={() => {}} />)
    await screen.findByText('打卡 4 / 7 天')
    expect(container.textContent).not.toMatch(/漏/)
  })
})
