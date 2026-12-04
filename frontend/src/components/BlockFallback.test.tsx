import { render, screen, fireEvent } from '@testing-library/react'
import { describe, it, expect, vi } from 'vitest'
import { BlockFallback } from './BlockFallback'

describe('BlockFallback', () => {
  it('展示事实文案与重试按钮', () => {
    render(<BlockFallback onRetry={() => {}} />)
    expect(screen.getByText('加载失败，请稍后重试')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '重试' })).toBeEnabled()
  })

  it('点击重试触发回调', () => {
    const onRetry = vi.fn()
    render(<BlockFallback onRetry={onRetry} />)
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    expect(onRetry).toHaveBeenCalledTimes(1)
  })

  it('重试进行中按钮换字并禁用', () => {
    render(<BlockFallback retrying onRetry={() => {}} />)
    const button = screen.getByRole('button', { name: '重试中…' })
    expect(button).toBeDisabled()
  })
})
