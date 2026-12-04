import { BlockFallback } from '@/components/BlockFallback'
import { BlockSkeleton } from '@/components/BlockSkeleton'
import { PanelCard } from '@/components/PanelCard'
import { cn } from '@/lib/utils'
import { getStats } from '@/lib/progressApi'
import { useRemoteData } from '@/lib/useRemoteData'

function todayIso(): string {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

/** 本月已过天数达到该阈值才展示完成率（小分母的百分比没有信息量） */
const MIN_RATE_SAMPLE_DAYS = 7

/**
 * 进度摘要卡片，对应 specs/homepage-progress-summary。
 * 首屏骨架 / 失败块重试 / 本月已过天数胶囊格：已打卡 ink 实格、补签同为 ink 实格但右上角带一个 on-ink 小点、未打卡 pill 浅灰格、今日 today-ring 描边；
 * 本月第 1-6 天只陈述天数、不起完成率大字；无连击类指标；dueDays=0 隐藏；refreshKey 变化重新取数。
 */
export function ProgressSummary({ refreshKey }: { refreshKey: number }) {
  const { data, failed, loading, retry } = useRemoteData(getStats, [refreshKey])

  if (failed) {
    return (
      <PanelCard testId="progress-card">
        <BlockFallback retrying={loading} onRetry={retry} />
      </PanelCard>
    )
  }
  if (!data) {
    return (
      <PanelCard testId="progress-card">
        <BlockSkeleton />
      </PanelCard>
    )
  }
  if (data.dueDays === 0) {
    return null
  }

  const today = todayIso()
  const showMetric = data.dueDays >= MIN_RATE_SAMPLE_DAYS

  return (
    <PanelCard testId="progress-card">
      {showMetric ? (
        <div>
          <p className="text-label-sm text-muted">本月完成率</p>
          <p className="mt-1 font-headline text-metric text-ink tabular-nums">{data.ratePercent}%</p>
        </div>
      ) : (
        <p className="text-card-title text-ink">本月已打卡 {data.checkedDays} 天</p>
      )}
      <div data-testid="heatmap" aria-hidden className="mt-4 grid grid-cols-7 gap-1.5">
        {data.days.map((day) => (
          <span
            key={day.date}
            data-date={day.date}
            className={cn(
              'relative h-6 rounded-cell',
              day.checkedIn ? 'bg-ink' : 'bg-pill',
              day.date === today && 'ring-2 ring-today-ring ring-offset-2 ring-offset-card'
            )}
          >
            {day.checkedIn && day.backfilled && (
              <span
                data-testid="backfill-dot"
                aria-hidden
                className="absolute right-1.5 top-1.5 h-2.5 w-2.5 rounded-full bg-on-ink"
              />
            )}
          </span>
        ))}
      </div>
      <p className="mt-3 text-label-sm text-muted tabular-nums">
        {showMetric
          ? `${data.dueDays} 天里完成 ${data.checkedDays} 天`
          : `本月第 ${data.dueDays} 天`}
      </p>
    </PanelCard>
  )
}
