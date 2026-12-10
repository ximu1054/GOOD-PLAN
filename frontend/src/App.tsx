import { useRef, useState } from 'react'
import { BottomNav, type TabId } from '@/components/BottomNav'
import { TodayFocus } from '@/components/TodayFocus'
import { ProgressSummary } from '@/components/ProgressSummary'
import { RejoinBanner } from '@/components/RejoinBanner'
import { NudgeCard } from '@/components/NudgeCard'
import { ProgressPage } from '@/components/ProgressPage'
import { GoalsTab } from '@/components/GoalsTab'
import { ReviewPage } from '@/components/ReviewPage'
import { AssistantPage } from '@/components/AssistantPage'
import { WeatherBadge } from '@/components/WeatherBadge'

function App() {
  const [tab, setTab] = useState<TabId>('today')
  const [statsVersion, setStatsVersion] = useState(0)
  const focusRef = useRef<HTMLDivElement>(null)
  const now = new Date()
  const dateLabel = `${now.getMonth() + 1}月${now.getDate()}日 · 周${'日一二三四五六'[now.getDay()]}`

  return (
    <div className="mx-auto flex h-dvh max-w-120 flex-col">
      <header className="flex items-center justify-between whitespace-nowrap px-5 pt-5 pb-3">
        <div className="flex items-center gap-1">
          <span className="font-headline text-card-title text-ink">归队</span>
          <span className="mt-2 inline-block h-2 w-2 rounded-pill bg-dot-accent" aria-hidden="true" />
        </div>
        <div className="flex items-center gap-1">
          <span className="font-mono text-mono-sm text-muted tabular-nums">
            {dateLabel}
          </span>
          <WeatherBadge />
        </div>
      </header>
      <main className="flex-1 overflow-y-auto px-4 pt-2 pb-28">
        {tab === 'today' ? (
          <div className="space-y-3.5">
            <RejoinBanner
              refreshKey={statsVersion}
              onRejoin={() => focusRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}
            />
            <div ref={focusRef}>
              <TodayFocus
                onGoToGoals={() => setTab('goals')}
                onCheckedIn={() => setStatsVersion((v) => v + 1)}
              />
            </div>
            <NudgeCard refreshKey={statsVersion} />
            <ProgressSummary refreshKey={statsVersion} />
          </div>
        ) : tab === 'progress' ? (
          <ProgressPage onGoToGoals={() => setTab('goals')} />
        ) : tab === 'goals' ? (
          <GoalsTab />
        ) : tab === 'review' ? (
          <ReviewPage onGoToToday={() => setTab('today')} />
        ) : (
          <AssistantPage />
        )}
      </main>
      <BottomNav active={tab} onChange={setTab} />
    </div>
  )
}

export default App