import { render, screen, within } from '@testing-library/react'
import { describe, it, expect } from 'vitest'
import { BottomNav } from './BottomNav'

/**
 * 端到端走查发现的缺陷（2026-12-05）：
 * 激活入口铺黑底（bg-ink），而 Button 的 ghost 变体自带 hover:text-accent-foreground，
 * 本主题 --accent-foreground = --ink，且 :hover 特异性高于普通类——
 * 鼠标停在激活项上时字色被拽回墨色，黑底黑字，图标与文字同时看不见。
 * 修复 = 激活分支显式声明 hover 时仍用反白色。
 */
describe('底部导航激活入口的悬停字色', () => {
  it('激活入口必须显式声明悬停时仍为反白色，否则鼠标一压上去字就消失', () => {
    render(<BottomNav active="review" onChange={() => {}} />)

    const review = screen.getByRole('button', { name: /复盘/ })

    expect(review.className).toContain('bg-ink')
    expect(review.className).toContain('hover:text-on-ink')
  })

  it('未激活入口不铺黑底，也不带反白悬停色', () => {
    render(<BottomNav active="review" onChange={() => {}} />)

    const today = screen.getByRole('button', { name: /今日/ })

    expect(today.className).not.toContain('bg-ink')
    expect(today.className).not.toContain('hover:text-on-ink')
  })

  /** 对应 homepage-shell 增量：导航第 5 个真实入口「助手」，与其他入口同等强度（不弱化） */
  it('五个入口含助手，选中时同样为实心胶囊且保留反白悬停色', () => {
    render(<BottomNav active="assistant" onChange={() => {}} />)

    const nav = screen.getByRole('navigation')
    expect(within(nav).getAllByRole('button')).toHaveLength(5)

    const assistant = screen.getByRole('button', { name: /助手/ })
    expect(assistant).toHaveAttribute('aria-current', 'page')
    expect(assistant.className).toContain('bg-ink')
    expect(assistant.className).toContain('hover:text-on-ink')
    expect(assistant.className).not.toMatch(/\sopacity-/)
  })
})
