import { render, screen, fireEvent } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { TodayFocus } from './TodayFocus'
import { getToday, checkIn, type TodayData } from '@/lib/todayApi'

vi.mock('@/lib/todayApi', () => ({ getToday: vi.fn(), checkIn: vi.fn() }))

const withGoal: TodayData = {
  goal: { title: '每天背单词', anchor: '吃完早饭' },
  today: { checkedIn: false, downgraded: false },
}

function mockData(data: TodayData) {
  vi.mocked(getToday).mockResolvedValue(data)
}

describe('今日焦点区', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockData(withGoal)
    vi.mocked(checkIn).mockResolvedValue({ checkedIn: true, downgraded: false })
  })

  it('展示问句与主目标名称，不出现连续天数', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    expect(await screen.findByText('今天完成了吗？')).toBeInTheDocument()
    expect(screen.getByText('每天背单词')).toBeInTheDocument()
    expect(screen.queryByText(/连续|streak/i)).not.toBeInTheDocument()
  })

  it('锚点非空时展示锚点提示', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    expect(await screen.findByText('锚点：吃完早饭')).toBeInTheDocument()
  })

  it('锚点为空时不展示锚点区域', async () => {
    mockData({ ...withGoal, goal: { title: '每天背单词', anchor: null } })
    render(<TodayFocus onGoToGoals={() => {}} />)
    await screen.findByText('每天背单词')
    expect(screen.queryByText(/锚点/)).not.toBeInTheDocument()
  })

  it('今日未打卡展示未完成态', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    expect(await screen.findByText('今天完成了吗？')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '今天完成了' })).toBeInTheDocument()
  })

  it('未完成态不重复表述状态', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    await screen.findByText('今天完成了吗？')
    expect(screen.queryByText('今天还没完成')).not.toBeInTheDocument()
  })

  it('完成态不并列展示问句与徽章', async () => {
    mockData({ ...withGoal, today: { checkedIn: true, downgraded: false } })
    render(<TodayFocus onGoToGoals={() => {}} />)
    await screen.findByText('今日已完成')
    expect(screen.queryByText('今天完成了吗？')).not.toBeInTheDocument()
    expect(screen.queryByText('已完成')).not.toBeInTheDocument()
  })

  it('今日已打卡展示已完成态', async () => {
    mockData({ ...withGoal, today: { checkedIn: true, downgraded: false } })
    render(<TodayFocus onGoToGoals={() => {}} />)
    expect(await screen.findByText('今日已完成')).toBeInTheDocument()
  })

  it('今日降级完成展示最小动作标记', async () => {
    mockData({ ...withGoal, today: { checkedIn: true, downgraded: true } })
    render(<TodayFocus onGoToGoals={() => {}} />)
    expect(await screen.findByText('今日已完成 · 最小动作')).toBeInTheDocument()
  })

  it('无目标时展示引导与去创建目标按钮，点击触发回调', async () => {
    mockData({ goal: null, today: { checkedIn: false, downgraded: false } })
    const onGoToGoals = vi.fn()
    render(<TodayFocus onGoToGoals={onGoToGoals} />)
    expect(
      await screen.findByText('还没有进行中的目标，先创建一个小到不可能失败的目标吧。'),
    ).toBeInTheDocument()
    const button = screen.getByRole('button', { name: '去创建目标' })
    expect(screen.queryByText('今天完成了吗？')).not.toBeInTheDocument()
    fireEvent.click(button)
    expect(onGoToGoals).toHaveBeenCalledTimes(1)
  })

  it('无目标时先给一句定位说明', async () => {
    mockData({ goal: null, today: { checkedIn: false, downgraded: false } })
    render(<TodayFocus onGoToGoals={() => {}} />)
    const intro = await screen.findByText('归队：把一件事变成每天的小动作。')
    expect(intro.textContent!.length).toBeLessThanOrEqual(20)
    expect(intro.className).toMatch(/text-card-title/)
    expect(intro.className).toMatch(/text-ink/)

    const button = screen.getByRole('button', { name: '去创建目标' })
    const guide = screen.getByText('还没有进行中的目标，先创建一个小到不可能失败的目标吧。')
    expect(guide.compareDocumentPosition(button) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(intro.compareDocumentPosition(guide) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('请求失败时展示失败文案', async () => {
    vi.mocked(getToday).mockRejectedValue(new Error('network'))
    render(<TodayFocus onGoToGoals={() => {}} />)
    expect(await screen.findByText('加载失败，请稍后重试')).toBeInTheDocument()
  })

  it('首屏未返回时展示骨架且不出现问句', () => {
    vi.mocked(getToday).mockReturnValue(new Promise<TodayData>(() => {}))
    render(<TodayFocus onGoToGoals={() => {}} />)
    expect(screen.getByTestId('block-skeleton')).toBeInTheDocument()
    expect(screen.queryByText('今天完成了吗？')).not.toBeInTheDocument()
  })

  it('取数失败时提供重试，点击后重新取数', async () => {
    vi.mocked(getToday).mockRejectedValueOnce(new Error('network'))
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '重试' }))

    expect(await screen.findByText('今天完成了吗？')).toBeInTheDocument()
    expect(getToday).toHaveBeenCalledTimes(2)
  })

  it('重试请求未返回时按钮变「重试中…」并禁用', async () => {
    vi.mocked(getToday)
      .mockRejectedValueOnce(new Error('network'))
      .mockReturnValueOnce(new Promise<TodayData>(() => {}))
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '重试' }))

    expect(await screen.findByRole('button', { name: '重试中…' })).toBeDisabled()
  })

  it('打卡 409 时展示先去创建一个目标的提示', async () => {
    vi.mocked(checkIn).mockRejectedValue(new Error('还没有进行中的目标，先去创建一个'))
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '今天完成了' }))

    expect(await screen.findByText('还没有进行中的目标，先去创建一个')).toBeInTheDocument()
  })

  it('已完成时不展示打卡入口', async () => {
    mockData({ ...withGoal, today: { checkedIn: true, downgraded: false } })
    render(<TodayFocus onGoToGoals={() => {}} />)
    await screen.findByText('今日已完成')
    expect(screen.queryByRole('button', { name: /今天完成了|最小动作/ })).not.toBeInTheDocument()
  })

  it('点击主按钮发起普通打卡并更新完成态，入口消失', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '今天完成了' }))
    expect(await screen.findByText('今日已完成')).toBeInTheDocument()
    expect(checkIn).toHaveBeenCalledWith(false)
    expect(screen.queryByRole('button', { name: '今天完成了' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /最小动作/ })).not.toBeInTheDocument()
  })

  it('点击降级入口发起降级打卡并展示最小动作标记', async () => {
    vi.mocked(checkIn).mockResolvedValue({ checkedIn: true, downgraded: true })
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '今天状态不好，按最小动作完成' }))
    expect(await screen.findByText('今日已完成 · 最小动作')).toBeInTheDocument()
    expect(checkIn).toHaveBeenCalledWith(true)
  })

  it('主按钮与降级入口的字号类', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    const button = await screen.findByRole('button', { name: '今天完成了' })
    expect(button.className).toMatch(/text-card-title/)
    expect(button.className).toMatch(/font-semibold/)
  })

  it('降级入口为通栏描边胶囊', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    const entry = await screen.findByRole('button', { name: '今天状态不好，按最小动作完成' })
    expect(entry.className).toMatch(/w-full/)
    expect(entry.className).toMatch(/rounded-pill/)
    expect(entry.className).toMatch(/border-hairline/)
    expect(entry.className).toMatch(/bg-card/)
    expect(entry.className).not.toMatch(/text-label-sm/)
  })

  it('请求进行中主按钮禁用并展示记录中', async () => {
    vi.mocked(checkIn).mockReturnValue(new Promise<never>(() => {}))
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '今天完成了' }))
    const pending = await screen.findByRole('button', { name: '记录中…' })
    expect(pending).toBeDisabled()
  })

  it('打卡失败展示失败文案并可重试', async () => {
    vi.mocked(checkIn).mockRejectedValue(new Error('打卡失败，请重试'))
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '今天完成了' }))
    expect(await screen.findByText('打卡失败，请重试')).toBeInTheDocument()
    const button = screen.getByRole('button', { name: '今天完成了' })
    expect(button).toBeEnabled()
    fireEvent.click(button)
    expect(checkIn).toHaveBeenCalledTimes(2)
  })

  it('完成态带一次性动效类', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '今天完成了' }))
    const status = await screen.findByText('今日已完成')
    expect(status.className).toMatch(/animate-/)
  })

  it('焦点区为圆角卡片容器', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    const heading = await screen.findByText('今天完成了吗？')
    const card = heading.closest('section')
    expect(card?.className).toMatch(/rounded-card/)
    expect(card?.className).toMatch(/bg-card/)
    expect(card?.className).toMatch(/border-hairline/)
  })

  it('目标名为 hero 级字号', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    const heading = await screen.findByText('每天背单词')
    expect(heading.className).toMatch(/text-hero/)
    expect(heading.className).toMatch(/font-headline/)
  })

  it('主按钮为 56px 高胶囊', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    const button = await screen.findByRole('button', { name: '今天完成了' })
    expect(button.className).toMatch(/h-14/)
    expect(button.className).toMatch(/rounded-pill/)
    expect(button.className).toMatch(/bg-ink/)
  })

  it('完成态展示对勾图形', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    fireEvent.click(await screen.findByRole('button', { name: '今天完成了' }))
    expect(await screen.findByRole('img', { name: '已完成对勾' })).toBeInTheDocument()
  })

  it('锚点为 chip 弱化样式', async () => {
    render(<TodayFocus onGoToGoals={() => {}} />)
    const chip = await screen.findByText('锚点：吃完早饭')
    expect(chip.className).toMatch(/text-label-sm/)
    expect(chip.className).toMatch(/rounded-pill/)
  })
})