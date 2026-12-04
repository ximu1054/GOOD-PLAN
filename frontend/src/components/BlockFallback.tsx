import { Button } from '@/components/ui/button'

/**
 * 块级失败态，对应 specs/visual-theme「块级状态三件套」。
 * 一句事实文案 + 重试按钮；文案不改写成「出错了」之类的口吻。
 */
export function BlockFallback({
  message = '加载失败，请稍后重试',
  retrying = false,
  onRetry,
}: {
  message?: string
  retrying?: boolean
  onRetry: () => void
}) {
  return (
    <div className="flex flex-col items-start gap-2.5">
      <p className="text-body-md text-muted">{message}</p>
      <Button variant="pill-outline" size="pill-sm" disabled={retrying} onClick={onRetry}>
        {retrying ? '重试中…' : '重试'}
      </Button>
    </div>
  )
}
