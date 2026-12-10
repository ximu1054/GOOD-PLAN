import { BookOpen, Bot, ChartNoAxesColumn, Sun, Target, type LucideIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'

export type TabId = 'today' | 'progress' | 'goals' | 'review' | 'assistant'

const items: { id: TabId; label: string; icon: LucideIcon }[] = [
  { id: 'today', label: '今日', icon: Sun },
  { id: 'progress', label: '进度', icon: ChartNoAxesColumn },
  { id: 'goals', label: '目标', icon: Target },
  { id: 'review', label: '复盘', icon: BookOpen },
  { id: 'assistant', label: '助手', icon: Bot },
]

export function BottomNav({
  active,
  onChange,
}: {
  active: TabId
  onChange: (tab: TabId) => void
}) {
  return (
    <nav className="fixed inset-x-0 bottom-4 z-10 px-4">
      <div className="mx-auto flex max-w-120 items-center gap-1 rounded-pill border border-hairline bg-card p-1.5 shadow-dock">
        {items.map((item) => (
          <Button
            key={item.id}
            variant="ghost"
            size="sm"
            aria-current={active === item.id ? 'page' : undefined}
            onClick={() => onChange(item.id)}
            className={cn(
              'flex h-12 flex-1 flex-col gap-0.5 rounded-pill',
              active === item.id
                ? 'bg-ink text-on-ink font-semibold hover:bg-ink hover:text-on-ink'
                : 'text-muted hover:bg-pill'
            )}
          >
            <item.icon size={20} strokeWidth={1.8} aria-hidden />
            <span className="text-label-sm">{item.label}</span>
          </Button>
        ))}
      </div>
    </nav>
  )
}