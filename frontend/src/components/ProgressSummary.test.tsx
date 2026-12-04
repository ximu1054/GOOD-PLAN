import { render, screen, act, fireEvent } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { ProgressSummary } from './ProgressSummary'
import { getStats, type StatsData } from '@/lib/progressApi'

vi.mock('@/lib/progressApi', () => ({ getStats: vi.fn() }))

const iso = (offset: number) => {
  const date = new Date()
  date.setDate(date.getDate() + offset)
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

/** 本月已过 7 天（达阈值），6 天打卡 */
const stats: StatsData = {
  ratePercent: 86,
  checkedDays: 6,
  dueDays: 7,
  days: [
    { date: iso(-6), checkedIn: true, backfilled: false },
    { date: iso(-5), checkedIn: true, backfilled: false },
    { date: iso(-4), checkedIn: true, backfilled: false },
    { date: iso(-3), checkedIn: true, backfilled: false },
    { date: iso(-2), checkedIn: true, backfilled: false },
    { date: iso(-1), checkedIn: false, backfilled: false },
    { date: iso(0), checkedIn: true, backfilled: false },
  ],
}

describe('进度摘要卡片', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getStats).mockResolvedValue(stats)
  })

  it('达阈值时展示完成率标题、百分比与说明行', async () => {
    render(<ProgressSummary refreshKey={0} />)
    expect(await screen.findByText('本月完成率')).toBeInTheDocument()
    expect(screen.getByText('86%')).toBeInTheDocument()
    expect(screen.getByText('7 天里完成 6 天')).toBeInTheDocument()
    expect(screen.queryByText(/本月第/)).not.toBeInTheDocument()
  })

  it('本月不足 7 天时只出已打卡天数与本月第 N 天', async () => {
    vi.mocked(getStats).mockResolvedValue({
      ratePercent: 100,
      checkedDays: 1,
      dueDays: 1,
      days: [{ date: iso(0), checkedIn: true, backfilled: false }],
    })
    render(<ProgressSummary refreshKey={0} />)
    expect(await screen.findByText('本月已打卡 1 天')).toBeInTheDocument()
    expect(screen.getByText('本月第 1 天')).toBeInTheDocument()
    expect(screen.queryByText('本月完成率')).not.toBeInTheDocument()
    expect(screen.queryByText('100%')).not.toBeInTheDocument()
  })

  it('满 7 天且全完成时展示完成率', async () => {
    vi.mocked(getStats).mockResolvedValue({
      ratePercent: 100,
      checkedDays: 7,
      dueDays: 7,
      days: Array.from({ length: 7 }, (_, i) => ({
        date: iso(i - 6),
        checkedIn: true,
        backfilled: false,
      })),
    })
    render(<ProgressSummary refreshKey={0} />)
    expect(await screen.findByText('本月完成率')).toBeInTheDocument()
    expect(screen.getByText('100%')).toBeInTheDocument()
    expect(screen.getByText('7 天里完成 7 天')).toBeInTheDocument()
  })

  it('热力图渲染 days.length 个格子且不出现连续天数', async () => {
    const { container } = render(<ProgressSummary refreshKey={0} />)
    await screen.findByText('86%')
    const heatmap = container.querySelector('[data-testid="heatmap"]')
    expect(heatmap).not.toBeNull()
    expect(heatmap?.children.length).toBe(7)
    expect(screen.queryByText(/连续|streak/i)).not.toBeInTheDocument()
  })

  it('今日格带 today-ring 且历史格不使future分支样式', async () => {
    vi.mocked(getStats).mockResolvedValue({
      ratePercent: 50,
      checkedDays: 1,
      dueDays: 2,
      days: [
        { date: iso(-1), checkedIn: true, backfilled: false },
        { date: iso(0), checkedIn: false, backfilled: false },
      ],
    })
    const { container } = render(<ProgressSummary refreshKey={0} />)
    await screen.findByText('本月第 2 天')
    const todayCell = container.querySelector(`[data-date="${iso(0)}"]`)
    expect(todayCell?.className).toMatch(/ring-today-ring/)
    expect(todayCell?.className).not.toMatch(/border-dashed/)
    const cells = container.querySelectorAll('[data-testid="heatmap"] > span')
    cells.forEach((cell) => expect(cell.className).not.toMatch(/border-dashed/))
  })

  it('取数失败展示兜底文案', async () => {
    vi.mocked(getStats).mockRejectedValue(new Error('网络错误'))
    render(<ProgressSummary refreshKey={0} />)
    expect(await screen.findByText('加载失败，请稍后重试')).toBeInTheDocument()
  })

  it('首屏未返回时展示骨架，不渲染卡片内容', () => {
    vi.mocked(getStats).mockReturnValue(new Promise<StatsData>(() => {}))
    render(<ProgressSummary refreshKey={0} />)
    expect(screen.getByTestId('block-skeleton')).toBeInTheDocument()
    expect(screen.queryByText('本月完成率')).not.toBeInTheDocument()
  })

  it('无目标（dueDays=0）时隐藏卡片', async () => {
    vi.mocked(getStats).mockResolvedValue({ ratePercent: 0, checkedDays: 0, dueDays: 0, days: [] })
    const { container } = render(<ProgressSummary refreshKey={0} />)
    await act(async () => {
      await Promise.resolve()
    })
    expect(container.querySelector('[data-testid="progress-card"]')).toBeNull()
  })

  it('取数失败时提供重试，点击后重新取数', async () => {
    vi.mocked(getStats).mockRejectedValueOnce(new Error('网络错误'))
    render(<ProgressSummary refreshKey={0} />)

    fireEvent.click(await screen.findByRole('button', { name: '重试' }))

    expect(getStats).toHaveBeenCalledTimes(2)
  })

  it('重试成功后失败块消失并展示百分比', async () => {
    vi.mocked(getStats).mockRejectedValueOnce(new Error('网络错误'))
    render(<ProgressSummary refreshKey={0} />)

    fireEvent.click(await screen.findByRole('button', { name: '重试' }))

    expect(await screen.findByText('86%')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '重试' })).not.toBeInTheDocument()
  })

  it('refreshKey 变化后重新取数', async () => {
    const { rerender } = render(<ProgressSummary refreshKey={0} />)
    await screen.findByText('86%')
    await act(async () => {
      rerender(<ProgressSummary refreshKey={1} />)
    })
    expect(getStats).toHaveBeenCalledTimes(2)
  })

  it('补签格同为实心，右上角带一个点，与当天打卡可区分', async () => {
    vi.mocked(getStats).mockResolvedValue({
      ratePercent: 100,
      checkedDays: 7,
      dueDays: 7,
      days: Array.from({ length: 7 }, (_, i) => ({
        date: iso(i - 6),
        checkedIn: true,
        backfilled: i === 0,
      })),
    })
    const { container } = render(<ProgressSummary refreshKey={0} />)
    await screen.findByText('100%')

    const backfilledCell = container.querySelector(`[data-date="${iso(-6)}"]`)
    const normalCell = container.querySelector(`[data-date="${iso(-5)}"]`)
    expect(backfilledCell?.className).toMatch(/bg-ink/)
    expect(backfilledCell?.querySelector('[data-testid="backfill-dot"]')?.className).toMatch(/bg-on-ink/)
    expect(normalCell?.className).toMatch(/bg-ink/)
    expect(normalCell?.querySelector('[data-testid="backfill-dot"]')).toBeNull()
  })
})
