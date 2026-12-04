import { useState } from 'react'

import { BlockFallback } from '@/components/BlockFallback'
import { BlockSkeleton } from '@/components/BlockSkeleton'
import { Button } from '@/components/ui/button'
import { PanelCard } from '@/components/PanelCard'
import { cn } from '@/lib/utils'
import { getProgress, type ProgressData } from '@/lib/progressApi'
import { backfillCheckIn } from '@/lib/todayApi'
import { useRemoteData } from '@/lib/useRemoteData'

/**
 * 进度 tab 完整页，对应 specs/homepage-progress-tab。
 * 整月月历热力图 + 按周完成率面积趋势；取数由本页发起，壳不取数；漏日为空格且不羞辱。
 * 月历与趋势来自同一请求，加载中出整页两块骨架，失败只出一张失败块。
 * 过去应打卡却漏掉的格子可点补签：先出行内确认，确认后才写入；成功后重用 retry() 重取整页。
 * 补签格与当天打卡同为实心，靠右上角一个小点留痕（当日验收修订：原白底空心被误读为未完成）。
 */
const WEEKDAYS = ['一', '二', '三', '四', '五', '六', '日']

const WIDTH = 320
const HEIGHT = 120
const PAD_L = 40
const PAD_R = 20
const PAD_T = 12
const PAD_B = 22

function todayIso(): string {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

export function ProgressPage({ onGoToGoals }: { onGoToGoals: () => void }) {
  const { data, failed, loading, retry } = useRemoteData(getProgress, [])

  if (failed) {
    return (
      <PanelCard>
        <BlockFallback retrying={loading} onRetry={retry} />
      </PanelCard>
    )
  }
  if (!data) {
    return (
      <div className="space-y-3.5">
        <PanelCard>
          <BlockSkeleton />
        </PanelCard>
        <PanelCard>
          <BlockSkeleton lines={4} />
        </PanelCard>
      </div>
    )
  }
  if (data.month.dueDays === 0) {
    return (
      <PanelCard>
        <p className="py-6 text-center text-body-md text-muted">还没有进行中的目标</p>
        <Button variant="pill" size="pill" className="w-full" onClick={onGoToGoals}>
          去创建目标
        </Button>
      </PanelCard>
    )
  }
  return (
    <div className="space-y-3.5">
      <MonthCard month={data.month} onBackfilled={retry} />
      <TrendCard trend={data.trend} />
    </div>
  )
}

function MonthCard({ month, onBackfilled }: { month: ProgressData['month']; onBackfilled: () => void }) {
  const [year, monthNumber] = month.month.split('-').map(Number)
  const offset = (new Date(year, monthNumber - 1, 1).getDay() + 6) % 7
  const today = todayIso()
  const [pendingDate, setPendingDate] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [backfillError, setBackfillError] = useState<string | null>(null)

  function openConfirm(date: string) {
    setPendingDate(date)
    setBackfillError(null)
  }

  function cancelConfirm() {
    setPendingDate(null)
    setBackfillError(null)
  }

  async function confirmBackfill() {
    if (!pendingDate) return
    setSubmitting(true)
    setBackfillError(null)
    try {
      await backfillCheckIn(pendingDate)
      setPendingDate(null)
      onBackfilled()
    } catch (error) {
      setBackfillError(error instanceof Error ? error.message : '补签失败，请重试')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <PanelCard testId="month-heatmap">
      <p className="text-label-sm text-muted">本月完成率</p>
      <p className="mt-1 font-headline text-metric text-ink tabular-nums">{month.ratePercent}%</p>
      <p className="mt-1 text-label-sm text-muted">
        已打卡 {month.checkedDays} / 应打卡 {month.dueDays} 天
      </p>
      <div
        data-testid="month-grid"
        role="group"
        aria-label="本月月历"
        className="mt-4 grid grid-cols-7 gap-1.5"
      >
        {WEEKDAYS.map((label) => (
          <span
            key={label}
            data-testid="weekday-label"
            className="text-center text-label-sm text-muted"
          >
            {label}
          </span>
        ))}
        {Array.from({ length: offset }, (_, index) => (
          <span key={`lead-${index}`} className="aspect-square rounded-cell bg-transparent" />
        ))}
        {month.days.map((day) => {
          const isToday = day.date === today
          const isFuture = day.date > today
          const canBackfill = day.due && !day.checkedIn && !isToday && !isFuture
          const cellClass = cn(
            'relative flex aspect-square items-center justify-center rounded-cell text-label-sm tabular-nums',
            day.due
              ? day.checkedIn
                ? 'bg-ink text-on-ink'
                : 'bg-pill text-muted'
              : 'bg-transparent text-muted/70',
            !day.due && isFuture && 'border border-dashed border-hairline',
            canBackfill && 'cursor-pointer',
            isToday && 'ring-2 ring-today-ring ring-offset-2 ring-offset-card'
          )
          const cellContent = (
            <>
              {Number(day.date.slice(8))}
              {day.backfilled && (
                <span
                  data-testid="backfill-dot"
                  aria-hidden
                  className="absolute right-1.5 top-1.5 h-2.5 w-2.5 rounded-full bg-on-ink"
                />
              )}
            </>
          )
          if (canBackfill) {
            return (
              <button
                key={day.date}
                type="button"
                data-testid="month-day"
                data-date={day.date}
                aria-label={`补签 ${Number(day.date.slice(5, 7))} 月 ${Number(day.date.slice(8))} 日`}
                className={cellClass}
                onClick={() => openConfirm(day.date)}
              >
                {cellContent}
              </button>
            )
          }
          return (
            <span key={day.date} data-testid="month-day" data-date={day.date} className={cellClass}>
              {cellContent}
            </span>
          )
        })}
      </div>
      {pendingDate && (
        <div className="mt-4 rounded-cell bg-pill/60 p-3">
          <p className="text-label-sm text-ink">
            {`补上 ${Number(pendingDate.slice(5, 7))} 月 ${Number(pendingDate.slice(8))} 日？补签会在日历上留下记号。`}
          </p>
          {backfillError && <p className="mt-1 text-label-sm text-ink">{backfillError}</p>}
          <div className="mt-2 flex gap-2">
            <Button variant="pill" size="pill-sm" disabled={submitting} onClick={confirmBackfill}>
              {submitting ? '补签中…' : '确认补签'}
            </Button>
            <Button
              variant="pill-outline"
              size="pill-sm"
              disabled={submitting}
              onClick={cancelConfirm}
            >
              取消
            </Button>
          </div>
        </div>
      )}
    </PanelCard>
  )
}

function TrendCard({ trend }: { trend: ProgressData['trend'] }) {
  const plotWidth = WIDTH - PAD_L - PAD_R
  const plotHeight = HEIGHT - PAD_T - PAD_B
  const count = trend.length
  const x = (index: number) =>
    PAD_L + (count === 1 ? plotWidth / 2 : (plotWidth * index) / (count - 1))
  const y = (rate: number) => PAD_T + plotHeight * (1 - rate / 100)
  const points = trend.map((point, index) => `${x(index)},${y(point.ratePercent)}`).join(' ')
  const area =
    count > 0
      ? `M ${x(0)} ${y(0)} L ${trend
          .map((point, index) => `${x(index)} ${y(point.ratePercent)}`)
          .join(' L ')} L ${x(count - 1)} ${y(0)} Z`
      : ''

  return (
    <PanelCard testId="trend-chart">
      <p className="text-card-title text-ink">完成率趋势</p>
      <p className="mt-0.5 text-label-sm text-muted">按周统计</p>
      <svg
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        className="mt-3 w-full"
        role="img"
        aria-label="完成率趋势面积图"
      >
        {[0, 50, 100].map((rate) => (
          <g key={rate}>
            <line
              x1={PAD_L}
              x2={WIDTH - PAD_R}
              y1={y(rate)}
              y2={y(rate)}
              className="stroke-hairline"
              strokeWidth="1"
            />
            <text
              x={PAD_L - 6}
              y={y(rate)}
              textAnchor="end"
              dominantBaseline="middle"
              className="fill-muted text-label-sm"
            >
              {rate}%
            </text>
          </g>
        ))}
        {count > 1 && <path d={area} className="fill-ink/5" stroke="none" />}
        {count > 1 && (
          <polyline
            points={points}
            fill="none"
            className="stroke-ink"
            strokeWidth="2"
            strokeLinejoin="round"
            strokeLinecap="round"
          />
        )}
        {trend.map((point, index) => (
          <circle
            key={point.weekStart}
            data-testid="trend-point"
            cx={x(index)}
            cy={y(point.ratePercent)}
            r="3"
            className="fill-ink"
          />
        ))}
        {trend.map((point, index) => (
          <text
            key={`label-${point.weekStart}`}
            x={x(index)}
            y={HEIGHT - 6}
            textAnchor="middle"
            className="fill-muted text-label-sm"
          >
            {point.weekStart.slice(5).replace('-', '/')}
          </text>
        ))}
      </svg>
    </PanelCard>
  )
}
