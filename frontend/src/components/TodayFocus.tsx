import { useEffect, useState } from 'react'
import { Target } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { BlockFallback } from '@/components/BlockFallback'
import { BlockSkeleton } from '@/components/BlockSkeleton'
import { PanelCard } from '@/components/PanelCard'
import { getToday, checkIn, type TodayData } from '@/lib/todayApi'

/**
 * 今日焦点区，对应 specs/homepage-today-focus。
 * 首屏骨架 / 失败块重试 / 无目标引导 / 打卡；打卡成功后需就地合并今日状态，
 * 公共取数封装不暴露 setter，因此这里自己管理取数。
 */
export function TodayFocus({
  onGoToGoals,
  onCheckedIn,
}: {
  onGoToGoals: () => void
  onCheckedIn?: () => void
}) {
  const [data, setData] = useState<TodayData | null>(null)
  const [failed, setFailed] = useState(false)
  const [loading, setLoading] = useState(true)
  const [attempt, setAttempt] = useState(0)
  const [submitting, setSubmitting] = useState(false)
  const [checkInError, setCheckInError] = useState<string | null>(null)

  useEffect(() => {
    let stale = false
    setLoading(true)
    getToday()
      .then((next) => {
        if (!stale) {
          setData(next)
          setFailed(false)
        }
      })
      .catch(() => {
        if (!stale) {
          setFailed(true)
        }
      })
      .finally(() => {
        if (!stale) {
          setLoading(false)
        }
      })
    return () => {
      stale = true
    }
  }, [attempt])

  async function handleCheckIn(downgraded: boolean) {
    setSubmitting(true)
    setCheckInError(null)
    try {
      const today = await checkIn(downgraded)
      setData((prev) => (prev ? { ...prev, today } : prev))
      onCheckedIn?.()
    } catch (error) {
      // 409 已被 todayApi 翻译成可行动文案，这里直出
      setCheckInError(error instanceof Error ? error.message : '打卡失败，请重试')
    } finally {
      setSubmitting(false)
    }
  }

  if (failed) {
    return (
      <PanelCard testId="today-focus">
        <BlockFallback retrying={loading} onRetry={() => setAttempt((value) => value + 1)} />
      </PanelCard>
    )
  }

  if (!data) {
    return (
      <PanelCard testId="today-focus">
        <BlockSkeleton variant="hero" />
      </PanelCard>
    )
  }

  if (!data.goal) {
    return (
      <PanelCard testId="today-focus">
        <div className="flex flex-col gap-3">
          <p className="text-card-title text-ink">归队：把一件事变成每天的小动作。</p>
          <p className="text-body-md text-muted">
            还没有进行中的目标，先创建一个小到不可能失败的目标吧。
          </p>
          <Button variant="pill" size="pill" className="w-full" onClick={onGoToGoals}>
            去创建目标
          </Button>
        </div>
      </PanelCard>
    )
  }

  return (
    <PanelCard testId="today-focus">
      <div className="flex flex-col gap-4">
        {!data.today.checkedIn && (
          <span className="text-label-sm text-muted">今天完成了吗？</span>
        )}

        <div className="flex flex-col gap-1.5">
          <h1 className="font-headline text-hero text-ink break-words text-balance">
            {data.goal.title}
          </h1>
          {data.goal.anchor && (
            <span className="inline-flex w-fit max-w-full items-center gap-1 rounded-pill bg-pill px-2.5 py-1 text-label-sm text-muted">
              <Target size={12} strokeWidth={1.8} aria-hidden />
              锚点：{data.goal.anchor}
            </span>
          )}
        </div>

        <div className="h-px bg-hairline" />

        {data.today.checkedIn ? (
          <div className="py-1 text-center">
            <div className="relative mx-auto mb-2.5 h-[72px] w-[72px]">
              <span className="absolute inset-0 rounded-pill border-2 border-ink/20 animate-[check-ring_600ms_ease-out_forwards]" />
              <svg viewBox="0 0 72 72" width="72" height="72" role="img" aria-label="已完成对勾">
                <circle cx="36" cy="36" r="32" strokeWidth="2.5" className="fill-pill stroke-ink" />
                <path
                  d="M22 37 L32 47 L51 26"
                  fill="none"
                  strokeWidth="4"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeDasharray="48"
                  strokeDashoffset="48"
                  className="stroke-ink animate-[check-draw_450ms_120ms_ease-out_forwards]"
                />
              </svg>
            </div>
            <p className="text-card-title text-ink animate-[pop_300ms_ease-out]">
              {data.today.downgraded ? '今日已完成 · 最小动作' : '今日已完成'}
            </p>
          </div>
        ) : (
          <div className="flex flex-col gap-2">
            <Button
              variant="pill"
              size="pill"
              className="w-full"
              disabled={submitting}
              onClick={() => handleCheckIn(false)}
            >
              {submitting ? '记录中…' : '今天完成了'}
            </Button>
            <Button
              variant="pill-outline"
              size="pill-sm"
              className="w-full"
              disabled={submitting}
              onClick={() => handleCheckIn(true)}
            >
              今天状态不好，按最小动作完成
            </Button>
            {checkInError && <p className="text-body-md text-error-ink">{checkInError}</p>}
          </div>
        )}
      </div>
    </PanelCard>
  )
}
