import { render, screen } from '@testing-library/react'
import { describe, it, expect } from 'vitest'
import { BlockSkeleton } from './BlockSkeleton'

describe('BlockSkeleton', () => {
  it('默认三行灰条，整块对读屏隐藏并标记忙', () => {
    render(<BlockSkeleton />)
    const root = screen.getByTestId('block-skeleton')
    expect(root).toHaveAttribute('aria-hidden', 'true')
    expect(root).toHaveAttribute('aria-busy', 'true')

    const bars = screen.getAllByTestId('skeleton-bar')
    expect(bars).toHaveLength(3)
    for (const bar of bars) {
      expect(bar.className).toMatch(/animate-pulse/)
      expect(bar.className).toMatch(/bg-pill/)
      expect(bar.className).toMatch(/rounded-cell/)
    }
  })

  it('lines 可指定灰条行数', () => {
    render(<BlockSkeleton lines={2} />)
    expect(screen.getAllByTestId('skeleton-bar')).toHaveLength(2)
  })

  it('hero 形态按焦点区结构给宽标题条 + 窄元信息条 + 按钮高块', () => {
    render(<BlockSkeleton variant="hero" />)
    const bars = screen.getAllByTestId('skeleton-bar')
    expect(bars).toHaveLength(3)
    expect(bars[2].className).toMatch(/h-14/)
  })
})
