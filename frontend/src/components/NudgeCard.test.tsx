import { render, screen, act, fireEvent, waitFor } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { NudgeCard } from './NudgeCard'
import { getNudge, dismissNudge, setNudgeEnabled, type NudgeData } from '@/lib/nudgeApi'

vi.mock('@/lib/nudgeApi', () => ({
  getNudge: vi.fn(),
  dismissNudge: vi.fn(),
  setNudgeEnabled: vi.fn(),
}))

const CONTENT = '最近节奏有点低谷——明天只做最小版就好：背 5 个单词'
const hit: NudgeData = { enabled: true, nudge: { content: CONTENT, ruleHit: 'recent_low' } }
const noNudge: NudgeData = { enabled: true, nudge: null }
const disabled: NudgeData = { enabled: false, nudge: null }

describe('低干预提醒卡片', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getNudge).mockResolvedValue(hit)
    vi.mocked(dismissNudge).mockResolvedValue(undefined)
    vi.mocked(setNudgeEnabled).mockResolvedValue(undefined)
  })

  it('命中时展示主文案、次要行与两个动作', async () => {
    render(<NudgeCard refreshKey={0} />)
    expect(await screen.findByText(CONTENT)).toBeInTheDocument()
    expect(screen.getByText('提前一天，轻推一下')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '知道了' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '不再提醒' })).toBeInTheDocument()
  })

  it('文案为事实陈述，不出现鸡汤、催促或羞辱字样', async () => {
    const { container } = render(<NudgeCard refreshKey={0} />)
    await screen.findByText(CONTENT)
    expect(container.textContent).not.toMatch(/加油|坚持住|别再|偷懒|落后|失败|连续|streak|赶紧|必须/i)
  })

  it('无提醒时不渲染', async () => {
    vi.mocked(getNudge).mockResolvedValue(noNudge)
    const { container } = render(<NudgeCard refreshKey={0} />)
    await act(async () => {
      await Promise.resolve()
    })
    expect(container.querySelector('[data-testid="nudge-card"]')).toBeNull()
  })

  it('干预开关关闭时不渲染', async () => {
    vi.mocked(getNudge).mockResolvedValue(disabled)
    const { container } = render(<NudgeCard refreshKey={0} />)
    await act(async () => {
      await Promise.resolve()
    })
    expect(container.querySelector('[data-testid="nudge-card"]')).toBeNull()
  })

  it('取数失败静默不渲染', async () => {
    vi.mocked(getNudge).mockRejectedValue(new Error('网络错误'))
    const { container } = render(<NudgeCard refreshKey={0} />)
    await act(async () => {
      await Promise.resolve()
    })
    expect(container.querySelector('[data-testid="nudge-card"]')).toBeNull()
    expect(container.textContent).not.toContain('加载失败')
  })

  it('refreshKey 变化后重新取数', async () => {
    const { rerender } = render(<NudgeCard refreshKey={0} />)
    await screen.findByText(CONTENT)
    await act(async () => {
      rerender(<NudgeCard refreshKey={1} />)
    })
    expect(getNudge).toHaveBeenCalledTimes(2)
  })

  it('点「知道了」调用 dismiss 并隐藏卡片', async () => {
    render(<NudgeCard refreshKey={0} />)
    fireEvent.click(await screen.findByRole('button', { name: '知道了' }))
    await waitFor(() => expect(screen.queryByText(CONTENT)).not.toBeInTheDocument())
    expect(dismissNudge).toHaveBeenCalledTimes(1)
  })

  it('点「不再提醒」调用 settings(false) 并隐藏卡片', async () => {
    render(<NudgeCard refreshKey={0} />)
    fireEvent.click(await screen.findByRole('button', { name: '不再提醒' }))
    await waitFor(() => expect(screen.queryByText(CONTENT)).not.toBeInTheDocument())
    expect(setNudgeEnabled).toHaveBeenCalledWith(false)
  })
})
