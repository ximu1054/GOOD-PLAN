import { useState } from 'react'

import { BlockFallback } from '@/components/BlockFallback'
import { BlockSkeleton } from '@/components/BlockSkeleton'
import { Button } from '@/components/ui/button'
import { PanelCard } from '@/components/PanelCard'
import { getReview } from '@/lib/reviewApi'
import { useRemoteData } from '@/lib/useRemoteData'

function formatDate(iso: string) {
  const [month, day] = iso.slice(5).split('-').map(Number)
  return `${month}月${day}日`
}

export function ReviewPage({ onGoToToday }: { onGoToToday: () => void }) {
  const { data, failed, loading, retry } = useRemoteData(getReview, [])
  const [currentIndex, setCurrentIndex] = useState(0)

  if (failed) {
    return (
      <PanelCard>
        <BlockFallback retrying={loading} onRetry={retry} />
      </PanelCard>
    )
  }

  if (!data) {
    return (
      <PanelCard>
        <BlockSkeleton />
      </PanelCard>
    )
  }

  const { weeks } = data
  if (weeks.length === 0) {
    return (
      <PanelCard>
        <p className="py-6 text-center text-body-md text-muted">还没有可复盘的完整一周</p>
        <Button variant="pill" size="pill" className="w-full" onClick={onGoToToday}>
          去今日打卡
        </Button>
      </PanelCard>
    )
  }

  const current = weeks[currentIndex]
  const total = weeks.length
  const label = currentIndex === 0 ? '上周' : `前 ${currentIndex + 1} 周`
  const canPrev = currentIndex < total - 1
  const canNewest = currentIndex > 0

  return (
    <PanelCard>
      <p className="text-label-sm text-muted">
        {formatDate(current.weekStart)}–{formatDate(current.weekEnd)} · {label}
      </p>
      <div className="mt-3 flex flex-col gap-3">
        <ReviewLine label="本周" text={current.whatHappened} />
        <ReviewLine label="可能为什么" text={current.possibleWhy} />
        <ReviewLine label="下周试一个" text={current.tryNext} />
      </div>
      {(canPrev || canNewest) && (
        <div className="mt-4 flex gap-2">
          {canPrev && (
            <Button
              variant="pill-outline"
              size="pill-sm"
              onClick={() => setCurrentIndex((i) => i + 1)}
            >
              查看上一周
            </Button>
          )}
          {canNewest && (
            <Button
              variant="pill-outline"
              size="pill-sm"
              onClick={() => setCurrentIndex(0)}
            >
              返回最新
            </Button>
          )}
        </div>
      )}
    </PanelCard>
  )
}

function ReviewLine({ label, text }: { label: string; text: string }) {
  return (
    <div className="rounded-cell bg-pill/60 p-3">
      <p className="text-label-sm text-muted">{label}</p>
      <p className="mt-1 text-body-md text-ink break-words">{text}</p>
    </div>
  )
}
