import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { ProgressPage } from './ProgressPage'
import { getProgress, type ProgressData } from '@/lib/progressApi'
import { backfillCheckIn } from '@/lib/todayApi'

vi.mock('@/lib/progressApi', () => ({ getProgress: vi.fn() }))
vi.mock('@/lib/todayApi', () => ({ backfillCheckIn: vi.fn() }))

const progress: ProgressData = {
  month: {
    month: '2026-12',
    ratePercent: 67,
    checkedDays: 4,
    dueDays: 6,
    days: [
      { date: '2026-12-01', due: false, checkedIn: false, backfilled: false },
      { date: '2026-12-10', due: true, checkedIn: true, backfilled: false },
      { date: '2026-12-11', due: true, checkedIn: true, backfilled: false },
      { date: '2026-12-12', due: true, checkedIn: true, backfilled: false },
      { date: '2026-12-13', due: true, checkedIn: true, backfilled: false },
      { date: '2026-12-14', due: true, checkedIn: false, backfilled: false },
      { date: '2026-12-15', due: true, checkedIn: false, backfilled: false },
      { date: '2026-12-16', due: false, checkedIn: false, backfilled: false },
    ],
  },
  trend: [
    { weekStart: '2026-12-07', ratePercent: 100, checkedDays: 7, dueDays: 7 },
    { weekStart: '2026-12-14', ratePercent: 0, checkedDays: 0, dueDays: 2 },
  ],
}

describe('进度完整页', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getProgress).mockResolvedValue(progress)
  })

  it('展示本月完成率与完成率趋势两张卡片', async () => {
    render(<ProgressPage onGoToGoals={() => {}} />)
    expect(await screen.findByText('本月完成率')).toBeInTheDocument()
    expect(screen.getByText('67%')).toBeInTheDocument()
    expect(screen.getByText('已打卡 4 / 应打卡 6 天')).toBeInTheDocument()
    expect(screen.getByText('完成率趋势')).toBeInTheDocument()
    expect(screen.getByText('按周统计')).toBeInTheDocument()
  })

  it('月历渲染 days.length 个日格与 7 个星期表头', async () => {
    const { container } = render(<ProgressPage onGoToGoals={() => {}} />)
    await screen.findByText('67%')
    expect(container.querySelectorAll('[data-testid="month-day"]')).toHaveLength(
      progress.month.days.length,
    )
    expect(container.querySelectorAll('[data-testid="weekday-label"]')).toHaveLength(7)
  })

  it('日格三态着色：已打卡实格、应打卡未打卡空格、非应打卡透明', async () => {
    const { container } = render(<ProgressPage onGoToGoals={() => {}} />)
    await screen.findByText('67%')
    const checked = container.querySelector('[data-date="2026-12-10"]')
    const missed = container.querySelector('[data-date="2026-12-14"]')
    const notDue = container.querySelector('[data-date="2026-12-01"]')
    expect(checked?.className).toMatch(/bg-ink/)
    expect(missed?.className).toMatch(/bg-pill/)
    expect(notDue?.className).toMatch(/bg-transparent/)
  })

  it('趋势圆点数等于周点数且不出现连续天数', async () => {
    const { container } = render(<ProgressPage onGoToGoals={() => {}} />)
    await screen.findByText('完成率趋势')
    expect(container.querySelectorAll('[data-testid="trend-point"]')).toHaveLength(
      progress.trend.length,
    )
    expect(screen.queryByText(/连续|streak/i)).not.toBeInTheDocument()
  })

  it('趋势图坐标轴文字不越出 viewBox（纵轴 100% 不裁切、横轴首末标签内收）', async () => {
    // 真实场景是 8 个周点，点数少时无法暴露标签重叠
    vi.mocked(getProgress).mockResolvedValue({
      ...progress,
      trend: [
        '2026-10-12',
        '2026-10-19',
        '2026-10-26',
        '2026-11-02',
        '2026-11-09',
        '2026-11-16',
        '2026-11-23',
        '2026-11-30',
      ].map((weekStart, index) => ({
        weekStart,
        ratePercent: 50 + index,
        checkedDays: 3,
        dueDays: 7,
      })),
    })
    const { container } = render(<ProgressPage onGoToGoals={() => {}} />)
    await screen.findByText('完成率趋势')
    const texts = Array.from(
      container.querySelectorAll<SVGTextElement>('[data-testid="trend-chart"] text'),
    )
    const yLabels = texts.filter((text) => text.textContent?.endsWith('%'))
    const weekLabels = texts.filter((text) => text.textContent?.includes('/'))
    expect(yLabels).toHaveLength(3)
    for (const label of yLabels) {
      expect(label.getAttribute('text-anchor')).toBe('end')
      // 「100%」约 29px 宽，右对齐点须距左边界留足空间，否则文字被 viewBox 裁掉
      expect(Number(label.getAttribute('x'))).toBeGreaterThanOrEqual(30)
    }
    expect(weekLabels).toHaveLength(8)
    const LABEL_WIDTH = 32
    const centers: number[] = []
    for (const label of weekLabels) {
      const x = Number(label.getAttribute('x'))
      const anchor = label.getAttribute('text-anchor')
      const left = anchor === 'start' ? x : anchor === 'end' ? x - LABEL_WIDTH : x - LABEL_WIDTH / 2
      const right = anchor === 'start' ? x + LABEL_WIDTH : anchor === 'end' ? x : x + LABEL_WIDTH / 2
      expect(left).toBeGreaterThanOrEqual(0)
      expect(right).toBeLessThanOrEqual(320)
      centers.push((left + right) / 2)
    }
    // 相邻周标签不得重叠（修复前首/末用 start/end 对齐会与邻格重叠约 8 单位）
    const sorted = [...centers].sort((a, b) => a - b)
    for (let index = 1; index < sorted.length; index += 1) {
      expect(sorted[index] - sorted[index - 1]).toBeGreaterThanOrEqual(LABEL_WIDTH)
    }
  })

  it('无目标时展示空态且不渲染图表', async () => {
    vi.mocked(getProgress).mockResolvedValue({
      month: { month: '2026-12', ratePercent: 0, checkedDays: 0, dueDays: 0, days: [] },
      trend: [],
    })
    render(<ProgressPage onGoToGoals={() => {}} />)
    expect(await screen.findByText('还没有进行中的目标')).toBeInTheDocument()
    expect(screen.queryByTestId('month-grid')).not.toBeInTheDocument()
    expect(screen.queryByTestId('trend-chart')).not.toBeInTheDocument()
  })

  it('取数失败展示兜底文案', async () => {
    vi.mocked(getProgress).mockRejectedValue(new Error('网络错误'))
    render(<ProgressPage onGoToGoals={() => {}} />)
    expect(await screen.findByText('加载失败，请稍后重试')).toBeInTheDocument()
  })

  it('首屏未返回时展示整页骨架且不出现本月完成率', () => {
    vi.mocked(getProgress).mockReturnValue(new Promise<ProgressData>(() => {}))
    const { container } = render(<ProgressPage onGoToGoals={() => {}} />)
    expect(container.querySelectorAll('[data-testid="block-skeleton"]')).toHaveLength(2)
    expect(screen.queryByText('本月完成率')).not.toBeInTheDocument()
  })

  it('取数失败时只出现一个重试按钮', async () => {
    vi.mocked(getProgress).mockRejectedValue(new Error('网络错误'))
    render(<ProgressPage onGoToGoals={() => {}} />)
    expect(await screen.findAllByRole('button', { name: '重试' })).toHaveLength(1)
    expect(screen.queryByTestId('month-grid')).not.toBeInTheDocument()
  })

  it('点重试后重新取数并把内容补上', async () => {
    vi.mocked(getProgress).mockRejectedValueOnce(new Error('网络错误'))
    render(<ProgressPage onGoToGoals={() => {}} />)

    fireEvent.click(await screen.findByRole('button', { name: '重试' }))

    expect(await screen.findByText('本月完成率')).toBeInTheDocument()
    expect(getProgress).toHaveBeenCalledTimes(2)
    expect(screen.queryByRole('button', { name: '重试' })).not.toBeInTheDocument()
  })

  it('空态提供去创建目标按钮并触发回调', async () => {
    vi.mocked(getProgress).mockResolvedValue({
      month: { month: '2026-12', ratePercent: 0, checkedDays: 0, dueDays: 0, days: [] },
      trend: [],
    })
    const onGoToGoals = vi.fn()
    render(<ProgressPage onGoToGoals={onGoToGoals} />)

    fireEvent.click(await screen.findByRole('button', { name: '去创建目标' }))

    expect(onGoToGoals).toHaveBeenCalledTimes(1)
  })
})

// 补签用例的日期必须相对「今天」构造：写死日期会落在未来，而未来格不可补
function isoOffset(offsetDays: number): string {
  const date = new Date()
  date.setDate(date.getDate() + offsetDays)
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

function dayLabel(iso: string): string {
  const [, month, day] = iso.split('-').map(Number)
  return `${month} 月 ${day} 日`
}

describe('月历补签', () => {
  const today = isoOffset(0)
  const missed = isoOffset(-2)
  const checkedPast = isoOffset(-1)
  const future = isoOffset(1)

  const backfillable: ProgressData = {
    month: {
      month: today.slice(0, 7),
      ratePercent: 25,
      checkedDays: 1,
      dueDays: 4,
      days: [
        { date: missed, due: true, checkedIn: false, backfilled: false },
        { date: checkedPast, due: true, checkedIn: true, backfilled: false },
        { date: today, due: true, checkedIn: false, backfilled: false },
        { date: future, due: false, checkedIn: false, backfilled: false },
      ],
    },
    trend: [{ weekStart: today, ratePercent: 25, checkedDays: 1, dueDays: 4 }],
  }

  const confirmText = `补上 ${dayLabel(missed)}？补签会在日历上留下记号。`

  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getProgress).mockResolvedValue(backfillable)
    vi.mocked(backfillCheckIn).mockResolvedValue({ date: missed, backfilled: true })
  })

  it('应打卡且未打卡的过去格可点，今天与已打卡格不可点', async () => {
    render(<ProgressPage onGoToGoals={() => {}} />)

    expect(await screen.findByRole('button', { name: `补签 ${dayLabel(missed)}` })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: `补签 ${dayLabel(today)}` })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: `补签 ${dayLabel(checkedPast)}` })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: `补签 ${dayLabel(future)}` })).not.toBeInTheDocument()
  })

  it('首次点击只出确认行，不发请求', async () => {
    render(<ProgressPage onGoToGoals={() => {}} />)

    fireEvent.click(await screen.findByRole('button', { name: `补签 ${dayLabel(missed)}` }))

    expect(await screen.findByText(confirmText)).toBeInTheDocument()
    expect(backfillCheckIn).not.toHaveBeenCalled()
    expect(getProgress).toHaveBeenCalledTimes(1)
  })

  it('点取消确认行消失且不发请求', async () => {
    render(<ProgressPage onGoToGoals={() => {}} />)

    fireEvent.click(await screen.findByRole('button', { name: `补签 ${dayLabel(missed)}` }))
    fireEvent.click(await screen.findByRole('button', { name: '取消' }))

    expect(screen.queryByText(confirmText)).not.toBeInTheDocument()
    expect(backfillCheckIn).not.toHaveBeenCalled()
  })

  it('确认补签后调用接口一次并重新取数', async () => {
    render(<ProgressPage onGoToGoals={() => {}} />)

    fireEvent.click(await screen.findByRole('button', { name: `补签 ${dayLabel(missed)}` }))
    fireEvent.click(await screen.findByRole('button', { name: '确认补签' }))

    await waitFor(() => expect(backfillCheckIn).toHaveBeenCalledTimes(1))
    expect(vi.mocked(backfillCheckIn).mock.calls[0][0]).toBe(missed)
    await waitFor(() => expect(getProgress).toHaveBeenCalledTimes(2))
    expect(screen.queryByText(confirmText)).not.toBeInTheDocument()
  })

  it('补签失败展示行内提示且不改动格子', async () => {
    vi.mocked(backfillCheckIn).mockRejectedValue(new Error('补签失败，请重试'))
    const { container } = render(<ProgressPage onGoToGoals={() => {}} />)

    fireEvent.click(await screen.findByRole('button', { name: `补签 ${dayLabel(missed)}` }))
    fireEvent.click(await screen.findByRole('button', { name: '确认补签' }))

    expect(await screen.findByText('补签失败，请重试')).toBeInTheDocument()
    expect(getProgress).toHaveBeenCalledTimes(1)
    expect(container.querySelector(`[data-date="${missed}"]`)?.className).toMatch(/bg-pill/)
  })

  it('补签格为实心带右上角点，当天打卡格不带点', async () => {
    vi.mocked(getProgress).mockResolvedValue({
      ...backfillable,
      month: {
        ...backfillable.month,
        days: [
          { date: missed, due: true, checkedIn: true, backfilled: true },
          { date: checkedPast, due: true, checkedIn: true, backfilled: false },
        ],
      },
    })
    const { container } = render(<ProgressPage onGoToGoals={() => {}} />)
    await screen.findByText('25%')

    const backfilledCell = container.querySelector(`[data-date="${missed}"]`)
    const normalCell = container.querySelector(`[data-date="${checkedPast}"]`)
    expect(backfilledCell?.className).toMatch(/bg-ink/)
    expect(backfilledCell?.querySelector('[data-testid="backfill-dot"]')?.className).toMatch(/bg-on-ink/)
    expect(normalCell?.className).toMatch(/bg-ink/)
    expect(normalCell?.querySelector('[data-testid="backfill-dot"]')).toBeNull()
  })

  it('补签请求未返回时按钮变「补签中…」并禁用', async () => {
    vi.mocked(backfillCheckIn).mockReturnValue(new Promise(() => {}))
    render(<ProgressPage onGoToGoals={() => {}} />)

    fireEvent.click(await screen.findByRole('button', { name: `补签 ${dayLabel(missed)}` }))
    fireEvent.click(await screen.findByRole('button', { name: '确认补签' }))

    expect(await screen.findByRole('button', { name: '补签中…' })).toBeDisabled()
  })
})
