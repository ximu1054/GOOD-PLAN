import type { ReactNode } from 'react'
import { cn } from '@/lib/utils'

const BASE = 'rounded-card border border-hairline bg-card p-5 shadow-card'

/**
 * 内容区卡片基座，对应 specs/homepage-shell 与 specs/visual-theme。
 * 统一 24px 圆角 + 纯白卡底 + hairline 描边 + 中性轻阴影；用 cn 合并，调用方可覆盖间距。
 */
export function PanelCard({
  testId,
  className,
  children,
}: {
  testId?: string
  className?: string
  children: ReactNode
}) {
  return (
    <section data-testid={testId} className={cn(BASE, className)}>
      {children}
    </section>
  )
}
