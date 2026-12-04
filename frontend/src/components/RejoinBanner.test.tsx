import { render, screen, act, fireEvent } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { RejoinBanner } from './RejoinBanner'
import { getRejoin, type RejoinData } from '@/lib/rejoinApi'

vi.mock('@/lib/rejoinApi', () => ({ getRejoin: vi.fn() }))

const broken: RejoinData = { broken: true, missedDays: 3, lastCheckInDate: '2026-12-13' }
const notBroken: RejoinData = { broken: false, missedDays: 0, lastCheckInDate: null }

describe('断签归队横幅', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getRejoin).mockResolvedValue(broken)
  })

  it('断签中展示主文案、断签天数与归队按钮', async () => {
    render(<RejoinBanner refreshKey={0} onRejoin={() => {}} />)
    expect(await screen.findByText('断签不清零，进度都还在')).toBeInTheDocument()
    expect(screen.getByText('已断签 3 天 · 随时归队')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '一键归队' })).toBeInTheDocument()
  })

  it('文案为事实陈述，不出现羞辱或 glorify 字样', async () => {
    const { container } = render(<RejoinBanner refreshKey={0} onRejoin={() => {}} />)
    await screen.findByText('断签不清零，进度都还在')
    expect(screen.queryByText(/连续|streak|失败/i)).not.toBeInTheDocument()
    expect(container.textContent).not.toContain('连续')
  })

  it('未断签时隐藏横幅', async () => {
    vi.mocked(getRejoin).mockResolvedValue(notBroken)
    const { container } = render(<RejoinBanner refreshKey={0} onRejoin={() => {}} />)
    await act(async () => {
      await Promise.resolve()
    })
    expect(container.querySelector('[data-testid="rejoin-banner"]')).toBeNull()
  })

  it('取数失败静默不渲染', async () => {
    vi.mocked(getRejoin).mockRejectedValue(new Error('网络错误'))
    const { container } = render(<RejoinBanner refreshKey={0} onRejoin={() => {}} />)
    await act(async () => {
      await Promise.resolve()
    })
    expect(container.querySelector('[data-testid="rejoin-banner"]')).toBeNull()
    expect(container.textContent).not.toContain('加载失败')
  })

  it('refreshKey 变化后重新取数', async () => {
    const { rerender } = render(<RejoinBanner refreshKey={0} onRejoin={() => {}} />)
    await screen.findByText('断签不清零，进度都还在')
    await act(async () => {
      rerender(<RejoinBanner refreshKey={1} onRejoin={() => {}} />)
    })
    expect(getRejoin).toHaveBeenCalledTimes(2)
  })

  it('点击归队按钮触发 onRejoin', async () => {
    const onRejoin = vi.fn()
    render(<RejoinBanner refreshKey={0} onRejoin={onRejoin} />)
    fireEvent.click(await screen.findByRole('button', { name: '一键归队' }))
    expect(onRejoin).toHaveBeenCalledTimes(1)
  })
})
