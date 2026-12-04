import { useState } from 'react'
import { Button } from '@/components/ui/button'
import { PanelCard } from '@/components/PanelCard'
import { dismissNudge, getNudge, setNudgeEnabled } from '@/lib/nudgeApi'
import { useRemoteData } from '@/lib/useRemoteData'

/**
 * 低干预提醒卡片，对应 specs/homepage-nudge-card。
 * nudge=null、开关关闭或取数失败时静默不渲染；文案由后端拼装，事实陈述 + 最小动作建议。
 * 两个动作都有进行中禁用与失败提示；失败不隐藏卡片，成功才隐藏。
 */
export function NudgeCard({ refreshKey }: { refreshKey: number }) {
  const { data, failed } = useRemoteData(getNudge, [refreshKey])
  const [hidden, setHidden] = useState(false)
  const [pending, setPending] = useState<'dismiss' | 'disable' | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)

  if (failed || !data || !data.enabled || !data.nudge || hidden) {
    return null
  }

  async function handleDismiss() {
    setPending('dismiss')
    setActionError(null)
    try {
      await dismissNudge()
      setHidden(true)
    } catch {
      setActionError('关闭提醒失败，请重试')
    } finally {
      setPending(null)
    }
  }

  async function handleDisable() {
    setPending('disable')
    setActionError(null)
    try {
      await setNudgeEnabled(false)
      setHidden(true)
    } catch {
      setActionError('关闭提醒失败，请重试')
    } finally {
      setPending(null)
    }
  }

  return (
    <PanelCard testId="nudge-card">
      <p className="text-card-title text-ink">{data.nudge.content}</p>
      <p className="mt-1 text-label-sm text-muted">提前一天，轻推一下</p>
      <div className="mt-3.5 flex items-center gap-2">
        <Button
          variant="pill-outline"
          size="pill-sm"
          disabled={pending !== null}
          onClick={handleDismiss}
        >
          {pending === 'dismiss' ? '处理中…' : '知道了'}
        </Button>
        <Button
          variant="ghost"
          size="sm"
          className="text-label-sm text-muted"
          disabled={pending !== null}
          onClick={handleDisable}
        >
          {pending === 'disable' ? '处理中…' : '不再提醒'}
        </Button>
      </div>
      {actionError && <p className="mt-2 text-body-md text-error-ink">{actionError}</p>}
    </PanelCard>
  )
}
