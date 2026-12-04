import { Button } from '@/components/ui/button'
import { PanelCard } from '@/components/PanelCard'
import { getRejoin } from '@/lib/rejoinApi'
import { useRemoteData } from '@/lib/useRemoteData'

/**
 * 断签归队条，对应 specs/homepage-rejoin-banner。
 * broken=false 或取数失败时静默不渲染；文案为事实陈述，无羞辱字样。
 */
export function RejoinBanner({ refreshKey, onRejoin }: { refreshKey: number; onRejoin: () => void }) {
  const { data, failed } = useRemoteData(getRejoin, [refreshKey])

  if (failed || !data || !data.broken) {
    return null
  }

  return (
    <PanelCard testId="rejoin-banner" className="flex items-center justify-between gap-3">
      <div className="min-w-0">
        <p className="text-card-title text-ink">断签不清零，进度都还在</p>
        <p className="mt-0.5 text-label-sm text-muted">已断签 {data.missedDays} 天 · 随时归队</p>
      </div>
      <Button
        variant="pill-outline"
        size="pill-sm"
        className="shrink-0"
        onClick={onRejoin}
      >
        一键归队
      </Button>
    </PanelCard>
  )
}
