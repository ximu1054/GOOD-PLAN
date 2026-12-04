import { cn } from '@/lib/utils'

type SkeletonVariant = 'lines' | 'hero'

/**
 * 块级首屏骨架，对应 specs/visual-theme「块级状态三件套」。
 * 形状按各块真实结构给固定高度，避免加载完成瞬间页面跳动。
 */
export function BlockSkeleton({
  lines = 3,
  variant = 'lines',
}: {
  lines?: number
  variant?: SkeletonVariant
}) {
  const bars =
    variant === 'hero'
      ? ['h-8 w-2/3', 'h-5 w-1/3', 'mt-1 h-14 w-full']
      : Array.from({ length: lines }, (_, index) => (index === 0 ? 'h-5 w-1/3' : 'h-4 w-full'))

  return (
    <div data-testid="block-skeleton" aria-hidden="true" aria-busy="true" className="flex flex-col gap-2.5">
      {bars.map((bar, index) => (
        <span
          key={index}
          data-testid="skeleton-bar"
          className={cn('block animate-pulse rounded-cell bg-pill', bar)}
        />
      ))}
    </div>
  )
}
