import { useEffect, useState } from 'react'
import { Button } from '@/components/ui/button'
import { BlockFallback } from '@/components/BlockFallback'
import { BlockSkeleton } from '@/components/BlockSkeleton'
import { PanelCard } from '@/components/PanelCard'
import {
  archiveGoal,
  checkupGoal,
  createGoal,
  getGoals,
  type GoalCheckupData,
  type GoalPayload,
  type GoalsData,
} from '@/lib/goalsApi'

type Warning = GoalCheckupData['warnings'][number]

type FormState = {
  title: string
  description: string
  miniAction: string
  anchor: string
}

const EMPTY_FORM: FormState = { title: '', description: '', miniAction: '', anchor: '' }

const LABEL_CLASS = 'text-label-lg text-ink'
const INPUT_CLASS =
  'mt-1.5 h-12 w-full rounded-input border border-hairline bg-canvas px-3.5 text-body-md text-ink outline-none transition-colors focus:border-ink'
const TEXTAREA_CLASS =
  'mt-1.5 w-full resize-none rounded-input border border-hairline bg-canvas px-3.5 py-3 text-body-md text-ink outline-none transition-colors focus:border-ink'

function formatMonthDay(iso: string | null): string {
  if (!iso) {
    return ''
  }
  const [, month, day] = iso.slice(0, 10).split('-')
  return `${Number(month)}月${Number(day)}日`
}

function toPayload(form: FormState): GoalPayload {
  return {
    title: form.title,
    description: form.description,
    miniAction: form.miniAction,
    anchor: form.anchor,
  }
}

/**
 * 目标 tab，对应 specs/homepage-goals-tab。
 * 进行中目标卡片 / 创建表单 / 已归档列表；体检先预警、用户确认后再创建；归档两步确认。
 * 体检请求本身失败时不阻断创建，给出「跳过体检直接创建」的兜底路径。
 */
export function GoalsTab() {
  const [data, setData] = useState<GoalsData | null>(null)
  const [failed, setFailed] = useState(false)
  const [loading, setLoading] = useState(true)
  const [confirmingArchive, setConfirmingArchive] = useState(false)
  const [archiving, setArchiving] = useState(false)
  const [archiveError, setArchiveError] = useState<string | null>(null)
  const [form, setForm] = useState<FormState>(EMPTY_FORM)
  const [formOpen, setFormOpen] = useState(true)
  const [warnings, setWarnings] = useState<Warning[]>([])
  const [checkupFailed, setCheckupFailed] = useState(false)
  const [titleError, setTitleError] = useState<string | null>(null)
  const [createError, setCreateError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function load() {
    setLoading(true)
    try {
      const next = await getGoals()
      setData(next)
      setFailed(false)
    } catch {
      setFailed(true)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    void load()
  }, [])

  function resetForm() {
    setForm(EMPTY_FORM)
    setWarnings([])
    setCheckupFailed(false)
    setTitleError(null)
    setCreateError(null)
  }

  function updateField(field: keyof FormState, value: string) {
    setForm((prev) => ({ ...prev, [field]: value }))
    setWarnings([])
    setCheckupFailed(false)
    setCreateError(null)
    setTitleError(null)
  }

  async function handleArchive() {
    if (!data?.activeGoal) {
      return
    }
    setArchiving(true)
    setArchiveError(null)
    try {
      await archiveGoal(data.activeGoal.id)
      setConfirmingArchive(false)
      await load()
    } catch (error) {
      setArchiveError(error instanceof Error ? error.message : '归档失败，请重试')
    } finally {
      setArchiving(false)
    }
  }

  async function submitGoal() {
    setSubmitting(true)
    setCreateError(null)
    try {
      await createGoal(toPayload(form))
      await load()
      resetForm()
    } catch (error) {
      setCreateError(error instanceof Error ? error.message : '提交失败，请重试')
    } finally {
      setSubmitting(false)
    }
  }

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault()
    if (submitting || warnings.length > 0) {
      return
    }
    if (!form.title.trim()) {
      setTitleError('请填写目标名')
      return
    }

    setSubmitting(true)
    setTitleError(null)
    setCreateError(null)
    setCheckupFailed(false)

    let warningsFromCheckup: Warning[] = []
    let checkupOk = true
    try {
      warningsFromCheckup = (await checkupGoal(toPayload(form))).warnings
    } catch {
      checkupOk = false
    }

    if (!checkupOk) {
      // 体检接口不可用是服务故障，不该把用户卡在这里：暴露跳过体检的路径
      setCheckupFailed(true)
      setSubmitting(false)
      return
    }
    if (warningsFromCheckup.length > 0) {
      setWarnings(warningsFromCheckup)
      setSubmitting(false)
      return
    }

    await submitGoal()
  }

  function handleCancelCreate() {
    resetForm()
    setFormOpen(false)
  }

  if (failed) {
    return (
      <PanelCard testId="goals-panel">
        <BlockFallback retrying={loading} onRetry={() => void load()} />
      </PanelCard>
    )
  }
  if (!data) {
    return (
      <PanelCard testId="goals-panel">
        <BlockSkeleton />
      </PanelCard>
    )
  }

  return (
    <div className="space-y-3.5">
      {data.activeGoal ? (
        <PanelCard testId="goal-card">
          <div className="flex items-center justify-between gap-2">
            <p className="text-label-sm text-muted">当前目标</p>
            <span className="shrink-0 rounded-pill bg-success-tint px-2.5 py-1 text-label-sm text-success-ink">
              进行中
            </span>
          </div>
          <h2 className="mt-2 break-words text-balance font-headline text-hero text-ink">
            {data.activeGoal.title}
          </h2>
          {data.activeGoal.description && (
            <p className="mt-2 line-clamp-2 break-words text-body-md text-muted">
              {data.activeGoal.description}
            </p>
          )}
          {data.activeGoal.miniAction && (
            <p className="mt-3 break-words text-label-lg text-ink">
              最小动作：{data.activeGoal.miniAction}
            </p>
          )}
          {data.activeGoal.anchor && (
            <div className="mt-2.5">
              <span className="inline-block max-w-full rounded-pill bg-pill px-3 py-1.5 text-label-sm break-words text-muted">
                锚点：{data.activeGoal.anchor}
              </span>
            </div>
          )}
          <p className="mt-3 font-mono text-mono-sm text-muted tabular-nums">
            自 {formatMonthDay(data.activeGoal.createdAt)} 起
          </p>
          <p className="mt-1.5 text-label-sm text-muted">同时只追 1 个目标，归档后可创建</p>

          <div className="mt-4 border-t border-hairline pt-4">
            {confirmingArchive ? (
              <div className="rounded-input bg-pill p-4">
                <p className="text-label-lg text-ink">归档后历史打卡保留。确认归档？</p>
                <div className="mt-3 flex gap-2">
                  <Button
                    variant="pill"
                    size="pill-sm"
                    className="flex-1"
                    disabled={archiving}
                    onClick={handleArchive}
                  >
                    {archiving ? '归档中…' : '确认归档'}
                  </Button>
                  <Button
                    variant="pill-outline"
                    size="pill-sm"
                    className="flex-1"
                    disabled={archiving}
                    onClick={() => setConfirmingArchive(false)}
                  >
                    取消
                  </Button>
                </div>
                {archiveError && <p className="mt-2 text-label-sm text-error-ink">{archiveError}</p>}
              </div>
            ) : (
              <Button
                variant="pill-outline"
                size="pill-sm"
                className="w-full"
                onClick={() => {
                  setConfirmingArchive(true)
                  setArchiveError(null)
                }}
              >
                归档目标
              </Button>
            )}
          </div>
        </PanelCard>
      ) : formOpen ? (
        <PanelCard testId="goal-form-card">
          <h2 className="text-card-title text-ink">创建一个目标</h2>
          <form className="mt-4 space-y-3.5" onSubmit={handleSubmit}>
            <div>
              <label htmlFor="goal-title" className={LABEL_CLASS}>
                目标名
              </label>
              <input
                id="goal-title"
                value={form.title}
                maxLength={255}
                onChange={(event) => updateField('title', event.target.value)}
                className={INPUT_CLASS}
              />
              {titleError && <p className="mt-1 text-label-sm text-error-ink">{titleError}</p>}
            </div>
            <div>
              <label htmlFor="goal-description" className={LABEL_CLASS}>
                描述
              </label>
              <textarea
                id="goal-description"
                rows={2}
                value={form.description}
                onChange={(event) => updateField('description', event.target.value)}
                className={TEXTAREA_CLASS}
              />
            </div>
            <div>
              <label htmlFor="goal-mini-action" className={LABEL_CLASS}>
                最小动作
              </label>
              <input
                id="goal-mini-action"
                value={form.miniAction}
                maxLength={255}
                onChange={(event) => updateField('miniAction', event.target.value)}
                className={INPUT_CLASS}
              />
            </div>
            <div>
              <label htmlFor="goal-anchor" className={LABEL_CLASS}>
                锚点
              </label>
              <input
                id="goal-anchor"
                value={form.anchor}
                maxLength={255}
                onChange={(event) => updateField('anchor', event.target.value)}
                className={INPUT_CLASS}
              />
            </div>

            {warnings.length > 0 && (
              <div
                data-testid="checkup-warnings"
                className="rounded-input border border-warn-ink/20 bg-warn-tint p-4"
              >
                {warnings.map((warning) => (
                  <div key={warning.code} className="space-y-1">
                    <p className="break-words text-label-lg text-warn-ink">{warning.message}</p>
                    <p className="break-words text-label-sm text-warn-ink/80">
                      {warning.suggestion}
                    </p>
                  </div>
                ))}
                <div className="mt-3 flex gap-2">
                  <Button
                    type="button"
                    variant="pill-outline"
                    size="pill-sm"
                    className="flex-1"
                    onClick={() => setWarnings([])}
                  >
                    按建议调整
                  </Button>
                  <Button
                    type="button"
                    variant="pill"
                    size="pill-sm"
                    className="flex-1"
                    disabled={submitting}
                    onClick={submitGoal}
                  >
                    {submitting ? '提交中…' : '仍然创建'}
                  </Button>
                </div>
              </div>
            )}

            {checkupFailed && (
              <div
                data-testid="checkup-fallback"
                className="rounded-input border border-warn-ink/20 bg-warn-tint p-4"
              >
                <p className="break-words text-label-lg text-warn-ink">
                  体检暂时不可用，可以跳过体检直接创建
                </p>
                <p className="mt-1 text-label-sm text-warn-ink/80">
                  创建后仍可随时归档，历史打卡不会被删
                </p>
                <Button
                  type="button"
                  variant="pill"
                  size="pill-sm"
                  className="mt-3 w-full"
                  disabled={submitting}
                  onClick={submitGoal}
                >
                  {submitting ? '提交中…' : '跳过体检直接创建'}
                </Button>
              </div>
            )}

            {warnings.length === 0 && (
              <Button type="submit" variant="pill" size="pill" className="w-full" disabled={submitting}>
                {submitting ? '提交中…' : '创建目标'}
              </Button>
            )}

            {createError && <p className="text-label-sm text-error-ink">{createError}</p>}

            <Button
              type="button"
              variant="pill-outline"
              size="pill-sm"
              className="w-full"
              onClick={handleCancelCreate}
            >
              取消
            </Button>
          </form>
        </PanelCard>
      ) : (
        <PanelCard testId="goal-form-collapsed">
          <p className="text-body-md text-muted">已经收起了表单，随时可以再创建一个目标。</p>
          <Button
            variant="pill"
            size="pill"
            className="mt-3 w-full"
            onClick={() => setFormOpen(true)}
          >
            创建目标
          </Button>
        </PanelCard>
      )}

      {data.archivedGoals.length > 0 && (
        <PanelCard testId="archived-goals">
          <p className="text-label-sm text-muted">已归档</p>
          <ul className="mt-3 space-y-2">
            {data.archivedGoals.map((goal) => (
              <li key={goal.id} className="rounded-input bg-pill px-3.5 py-3">
                <p className="break-words text-label-lg text-ink">{goal.title}</p>
                <p className="mt-0.5 font-mono text-mono-sm text-muted tabular-nums">
                  已归档 · {formatMonthDay(goal.archivedAt)}
                </p>
              </li>
            ))}
          </ul>
        </PanelCard>
      )}
    </div>
  )
}
