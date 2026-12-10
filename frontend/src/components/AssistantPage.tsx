import { useEffect, useRef, useState } from 'react'
import { Button } from '@/components/ui/button'
import { PanelCard } from '@/components/PanelCard'
import {
  askAssistant,
  requestPlanDraft,
  requestPlanProposal,
  executePlan,
  ARCHIVE_THEN_CREATE_FAILURE,
} from '@/lib/assistantApi'
import type { AssistantTurn, PlanProposalData } from '@/lib/assistantApi'
import type { GoalPayload } from '@/lib/goalsApi'
import { cn } from '@/lib/utils'

type Turn = AssistantTurn

const GUIDE = '说说你要追的目标，或者哪里卡住了。'
const EMPTY_HINT = '请填写要问的内容'
const PENDING = '正在想…'
const FAILURE = '发送失败，请重试'
const PLAN_EMPTY_HINT = '请填写目标内容'
const EXECUTED = '新目标已创建。'

/** 计划流程阶段（add-case-grounded-plan-flow design 第 5 节）：chat 为既有对话，其余为两段确认流程。 */
type PlanStage = 'chat' | 'input' | 'draft' | 'proposal' | 'done'

/** 排播节奏（design 3.4）：先思考期、再逐字、句间有呼吸。与后端节流常量同样不做配置项。 */
const FIRST_BEAT_DELAY = 1100
const CHAR_INTERVAL = 55
const SENTENCE_PAUSE = 260

/** 一段已到达但尚未吐完的文字 */
type Segment = { text: string; index: number }

const ROW_CLASS = 'max-w-3/4 break-words rounded-input px-3.5 py-2.5 text-body-md'
const INPUT_CLASS =
  'h-12 min-w-0 flex-1 rounded-input border border-hairline bg-canvas px-3.5 text-body-md text-ink outline-none transition-colors focus:border-ink disabled:opacity-50'

/** 贴底判定容差：取一行字的高度（text-body-md 24px），不取 2px——理由见贴底监听副作用的注释。 */
const FOLLOW_TOLERANCE = 24

/**
 * 助手对话面板，对应 specs/ai-planning-chat。
 * 对话历史只在组件 state 里（不落库，刷新即清空），渲染在内容区内随 main 滚动，不自建滚动容器。
 * 不用 useRemoteData：流式逐段追加与一次性 GET 取数语义不匹配。
 */
export function AssistantPage() {
  const [turns, setTurns] = useState<Turn[]>([])
  const [draft, setDraft] = useState('')
  const [sending, setSending] = useState(false)
  const [typing, setTyping] = useState(false)
  const [failed, setFailed] = useState(false)
  const [hint, setHint] = useState(false)
  const lastQuestion = useRef('')
  /** 面板根节点：用它找到壳的唯一滚动容器 main（不新增容器、不改壳） */
  const panelRef = useRef<HTMLDivElement>(null)
  /** 贴底跟随开关（fix-assistant-thread-autoscroll T4）：用户向上翻看历史时置 false，主动推进对话时恢复 */
  const pinnedRef = useRef(true)
  const queueRef = useRef<Segment[]>([])
  const shownRef = useRef('')
  const timerRef = useRef(0)
  const finishedRef = useRef(true)

  // 计划流程状态：草案吐字复用既有排播链（modeRef 切换 commit 目标），提案/执行为一次性 JSON 请求
  const [planStage, setPlanStage] = useState<PlanStage>('chat')
  const [planGoal, setPlanGoal] = useState('')
  const [planText, setPlanText] = useState('')
  const [proposal, setProposal] = useState<PlanProposalData | null>(null)
  const [planFailed, setPlanFailed] = useState<string | null>(null)
  const [planBusy, setPlanBusy] = useState(false)
  const [planHint, setPlanHint] = useState(false)
  /** 意图询问待选（add-plan-intent-offer）：末条助手行为问话且未选过出路 */
  const [offerPending, setOfferPending] = useState(false)
  const modeRef = useRef<'chat' | 'plan'>('chat')
  /** 归档已成功而创建失败时置 true：重试只补创建，不重复归档 */
  const archivedRef = useRef(false)
  const retryRef = useRef<() => void>(() => {})
  /** 本轮重试上下文（审查 M1）：decline 轮重试仍带 skip、历史只带往轮，不靠 turns 形状反推 */
  const retryContextRef = useRef<{ history: Turn[]; skip: boolean }>({ history: [], skip: false })

  useEffect(() => {
    // 空态（还没问过）无东西可跟，不滚
    if (turns.length === 0) return
    // 用户正在往上翻旧消息时不硬拽回去（规格「向上翻看历史时不硬拉回」）
    if (!pinnedRef.current) return
    // T7 真机实测推翻旧做法：`scrollIntoView` 对齐的是锚点本身，而内容区给 dock 预留的
    // 112px 留白在锚点之后，贴到锚点时输入行仍压在 dock 下（实测 gapToBottom 131~151）。
    // 真正的“跟到底”只能把滚动容器推到 scrollHeight，让那段留白留在输入卡下面。
    // 依赖必须带上 planText / planStage（草案文案走 planText，T2 实测草案卡距底差 41px），
    // 并带上 planFailed / offerPending（审查 B1：执行失败与询问按钮出现时四个旧依赖全不变，
    // 而「已归档旧目标但创建失败」这条提示用户必须看见）。
    const host = panelRef.current?.closest('main')
    if (host) host.scrollTop = host.scrollHeight
    // 滚动容器由面板根节点 closest 取：不新增容器、不改壳，也不需把 ref 在两个副作用之间递
  }, [turns, failed, planText, planStage, planFailed, offerPending])

  /**
   * 贴底判定：监听壳的唯一滚动容器 main（经 closest 取，不新增容器、不改壳）。
   * 容差取一行高（24px）而不是 2px：写入 scrollHeight 会被浏览器钳到底，
   * 而下一拍上屏又让内容长高一行，浏览器会自己补发一次 scroll 事件；
   * 容差给小了就会把“内容长高”误判成“用户在翻”，从此静默停止跟随（审查 A1）。
   */
  useEffect(() => {
    const host = panelRef.current?.closest('main')
    if (!host) return
    const onScroll = () => {
      pinnedRef.current = host.scrollHeight - host.clientHeight - host.scrollTop <= FOLLOW_TOLERANCE
    }
    host.addEventListener('scroll', onScroll)
    return () => host.removeEventListener('scroll', onScroll)
  }, [])

  // 切走面板会卸载本组件：停掉排播链，剩余文字丢弃（对话本就不落库）
  useEffect(() => () => window.clearTimeout(timerRef.current), [])

  /** 把已吐出的文字写进当前目标行（shownRef 是唯一真源）：对话写 turns，计划写 planText */
  function commit() {
    const text = shownRef.current
    if (modeRef.current === 'plan') {
      setPlanText(text)
      return
    }
    setTurns((prev) => {
      if (prev.length === 0) return prev
      const next = [...prev]
      next[next.length - 1] = { role: 'assistant', text }
      return next
    })
  }

  /** 一拍：吐一个字符；段末留一次呼吸；队列暂空就等下一段 */
  function beat() {
    const head = queueRef.current[0]
    if (head && head.index < head.text.length) {
      shownRef.current += head.text[head.index]
      head.index += 1
      commit()
      if (head.index >= head.text.length) {
        queueRef.current.shift()
        timerRef.current = window.setTimeout(beat, SENTENCE_PAUSE)
      } else {
        timerRef.current = window.setTimeout(beat, CHAR_INTERVAL)
      }
      return
    }
    if (queueRef.current.length === 0 && finishedRef.current) {
      setTyping(false)
      return
    }
    timerRef.current = window.setTimeout(beat, CHAR_INTERVAL)
  }

  function enqueueSegment(delta: string) {
    queueRef.current.push({ text: delta, index: 0 })
  }

  /** 一次性补上排队中的剩余文字：失败时用，保证「看到的」等于「已收到的」 */
  function flush() {
    window.clearTimeout(timerRef.current)
    for (const segment of queueRef.current) {
      shownRef.current += segment.text.slice(segment.index)
    }
    queueRef.current = []
    commit()
    setTyping(false)
  }

  function startTyping() {
    window.clearTimeout(timerRef.current)
    finishedRef.current = false
    setTyping(true)
    timerRef.current = window.setTimeout(beat, FIRST_BEAT_DELAY)
  }

  async function stream(question: string, history: Turn[], skipPlanIntent = false) {
    modeRef.current = 'chat'
    setSending(true)
    setFailed(false)
    setOfferPending(false)
    shownRef.current = ''
    queueRef.current = []
    startTyping()
    try {
      const result = await askAssistant(question, history, enqueueSegment, skipPlanIntent)
      finishedRef.current = true
      setOfferPending(result.planOffer)
    } catch {
      finishedRef.current = true
      flush()
      setFailed(true)
    } finally {
      setSending(false)
    }
  }

  /** 请求在途或文字未吐完，都还不能发下一句 */
  const busy = sending || typing

  function send() {
    const question = draft.trim()
    if (!question) {
      setHint(true)
      return
    }
    setHint(false)
    // 发新提问 = 新意图：即使上一轮用户往上翻了，也恢复跟到底
    beginIntent()
    lastQuestion.current = question
    const history = turns.filter((turn) => turn.text !== '')
    retryContextRef.current = { history, skip: false }
    setTurns((prev) => [...prev, { role: 'user', text: question }, { role: 'assistant', text: '' }])
    setDraft('')
    void stream(question, history)
  }

  /**
   * 用户主动推进对话/流程 = 新意图：恢复贴底跟随（审查 B2）。
   * 旧做法只在 `send()` 里复位，而计划流程里没有 chat 输入框——
   * 用户上翻后进计划就再也解不开锁，只能自己滚到距底几像素内。
   */
  function beginIntent() {
    pinnedRef.current = true
  }

  /** 重发同一句：重发会得到整条新回复，故本轮残句作废（清回占位）；历史与 skip 取本轮上下文 */
  function retry() {
    beginIntent()
    const context = retryContextRef.current
    setTurns((prev) =>
      prev.map((turn, index) =>
        index === prev.length - 1 ? { role: 'assistant', text: '' } : turn,
      ),
    )
    void stream(lastQuestion.current, context.history, context.skip)
  }

  // ---------- 计划流程（add-case-grounded-plan-flow design 第 5 节：两段确认，无自动执行） ----------

  /** 草案流：复用既有排播链逐字上屏，失败时补齐已收文本并给重试 */
  async function runDraft(goalText: string) {
    beginIntent()
    modeRef.current = 'plan'
    setPlanStage('draft')
    setPlanFailed(null)
    setPlanText('')
    retryRef.current = () => void runDraft(goalText)
    setSending(true)
    shownRef.current = ''
    queueRef.current = []
    startTyping()
    try {
      await requestPlanDraft(goalText, enqueueSegment)
      finishedRef.current = true
    } catch {
      finishedRef.current = true
      flush()
      setPlanFailed(FAILURE)
    } finally {
      setSending(false)
    }
  }

  function generateDraft() {
    const goalText = planGoal.trim()
    if (!goalText) {
      setPlanHint(true)
      return
    }
    setPlanHint(false)
    void runDraft(goalText)
  }

  /** 第一段确认：拿已吐完的草案全文去换结构化提案；失败留在草案态给重试 */
  async function confirmPlan() {
    beginIntent()
    setPlanBusy(true)
    setPlanFailed(null)
    retryRef.current = () => void confirmPlan()
    try {
      const data = await requestPlanProposal(planGoal.trim(), shownRef.current)
      setProposal(data)
      setPlanStage('proposal')
    } catch {
      setPlanFailed(FAILURE)
    } finally {
      setPlanBusy(false)
    }
  }

  /** 第二段确认：归档旧目标（若有）+ 创建新目标；归档已成功而创建失败时重试只补创建 */
  async function execute() {
    if (!proposal) return
    beginIntent()
    setPlanBusy(true)
    setPlanFailed(null)
    retryRef.current = () => void execute()
    const payload: GoalPayload = {
      title: proposal.title,
      description: proposal.description,
      miniAction: proposal.miniAction,
      anchor: proposal.anchor,
    }
    const archiveId = archivedRef.current ? null : (proposal.willArchive?.id ?? null)
    try {
      await executePlan(archiveId, payload)
      setPlanStage('done')
    } catch (error) {
      const message = error instanceof Error ? error.message : FAILURE
      if (message === ARCHIVE_THEN_CREATE_FAILURE) archivedRef.current = true
      setPlanFailed(message)
    } finally {
      setPlanBusy(false)
    }
  }

  /** 取消 / 再改改：回输入态，不写库；目标文本保留可编辑 */
  function backToInput() {
    beginIntent()
    window.clearTimeout(timerRef.current)
    queueRef.current = []
    shownRef.current = ''
    setPlanStage('input')
    setProposal(null)
    setPlanFailed(null)
    setPlanText('')
  }

  /** 返回对话：清空计划流程全部状态 */
  function resetPlan() {
    beginIntent()
    modeRef.current = 'chat'
    archivedRef.current = false
    setOfferPending(false)
    setPlanStage('chat')
    setPlanGoal('')
    setPlanText('')
    setProposal(null)
    setPlanFailed(null)
  }

  /** 询问出路一：进计划流程，原话预填进目标框（零额外请求） */
  function acceptOffer() {
    beginIntent()
    setOfferPending(false)
    setPlanGoal(lastQuestion.current)
    setPlanStage('input')
  }

  /** 询问出路二：带 skip 重发原话走原回复管线；问话留历史、用户消息不重复 */
  function declineOffer() {
    beginIntent()
    setOfferPending(false)
    // 同 retry 口径：历史去掉本轮问答两行（原话用户行 + offer 行）；问话行保留在屏上，新回复追加一行
    const prior = turns.slice(0, -2).filter((turn) => turn.text !== '')
    retryContextRef.current = { history: prior, skip: true }
    setTurns((prev) => [...prev, { role: 'assistant', text: '' }])
    void stream(lastQuestion.current, prior, true)
  }

  /** 计划流程失败块：一句事实文案 + 重试（沿用失败块口径，不新增动效） */
  const planFailureBlock = planFailed && (
    <div className="flex items-center gap-2">
      <span className="text-label-sm text-muted">{planFailed}</span>
      <Button variant="pill-outline" size="pill-sm" onClick={() => retryRef.current()}>
        重试
      </Button>
    </div>
  )

  return (
    <div ref={panelRef} className="flex flex-col gap-3">
      {turns.length === 0 ? (
        <PanelCard testId="assistant-empty">
          <p className="text-body-md text-muted">{GUIDE}</p>
        </PanelCard>
      ) : (
        <PanelCard testId="assistant-thread">
          <ul className="flex flex-col gap-2.5">
            {turns.map((turn, index) => {
              const placeholder = turn.text === '' && index === turns.length - 1
              // 等待提示只在真正在途时出现：一个片段都没收到就失败时，本轮助手行整体不渲染
              if (placeholder && !busy) return null
              return (
                <li
                  key={`${turn.role}-${index}`}
                  className={cn(
                    ROW_CLASS,
                    turn.role === 'user' ? 'ml-auto bg-ink text-on-ink' : 'mr-auto bg-pill text-ink',
                  )}
                >
                  {placeholder ? (
                    /* 等待期沿用骨架块同一种呼吸，不新增循环动效元件（styling-conventions 动效条款） */
                    <span className="animate-pulse text-label-sm text-muted">{PENDING}</span>
                  ) : (
                    turn.text
                  )}
                </li>
              )
            })}
          </ul>
          {/* 意图询问按钮组（add-plan-intent-offer）：选过即消失，问话留历史；busy 时禁用 */}
          {offerPending && (
            <div className="mt-3 flex items-center gap-2.5">
              <Button variant="pill" size="pill-sm" onClick={acceptOffer} disabled={busy}>
                好，做计划
              </Button>
              <Button variant="pill-outline" size="pill-sm" onClick={declineOffer} disabled={busy}>
                不用，就聊聊
              </Button>
            </div>
          )}
          {/* M1：计划流程激活时 chat 失败块不渲染，避免重试把排播链切回 chat 造成跨模式串扰 */}
          {failed && planStage === 'chat' && (
            <div className="mt-3 flex items-center gap-2">
              <span className="text-label-sm text-muted">{FAILURE}</span>
              {/* 重发在途时整个失败块不渲染，按钮拿不到禁用态，故不挂 disabled */}
              <Button variant="pill-outline" size="pill-sm" onClick={retry}>
                重试
              </Button>
            </div>
          )}
        </PanelCard>
      )}

      {planStage === 'chat' && (
        <PanelCard testId="assistant-composer" className="flex items-center gap-2.5">
          <input
            aria-label="想问的内容"
            className={INPUT_CLASS}
            value={draft}
            disabled={busy}
            placeholder="想问什么，直接说"
            onChange={(event) => {
              setDraft(event.target.value)
              if (hint) setHint(false)
            }}
            onKeyDown={(event) => {
              if (event.key === 'Enter') send()
            }}
          />
          <Button variant="pill" size="pill-sm" onClick={send} disabled={busy}>
            发送
          </Button>
          {hint && <p className="text-label-sm text-muted">{EMPTY_HINT}</p>}
        </PanelCard>
      )}

      {planStage === 'input' && (
        <PanelCard testId="plan-input" className="flex flex-col gap-2.5">
          <input
            aria-label="想追的目标"
            className={INPUT_CLASS}
            value={planGoal}
            placeholder="说说你想追的目标"
            onChange={(event) => {
              setPlanGoal(event.target.value)
              if (planHint) setPlanHint(false)
            }}
            onKeyDown={(event) => {
              if (event.key === 'Enter') generateDraft()
            }}
          />
          <div className="flex items-center gap-2.5">
            <Button variant="pill" size="pill-sm" onClick={generateDraft}>
              生成草案
            </Button>
            <Button variant="pill-outline" size="pill-sm" onClick={resetPlan}>
              返回
            </Button>
            {planHint && <p className="text-label-sm text-muted">{PLAN_EMPTY_HINT}</p>}
          </div>
        </PanelCard>
      )}

      {planStage === 'draft' && (
        <PanelCard testId="plan-draft" className="flex flex-col gap-2.5">
          {planText === '' && busy && (
            <span className="animate-pulse text-label-sm text-muted">{PENDING}</span>
          )}
          {planText !== '' && <p className="text-body-md text-ink">{planText}</p>}
          {planFailureBlock}
          {!busy && !planFailed && planText !== '' && (
            <div className="flex items-center gap-2.5">
              <Button variant="pill" size="pill-sm" onClick={() => void confirmPlan()} disabled={planBusy}>
                确认计划
              </Button>
              <Button variant="pill-outline" size="pill-sm" onClick={backToInput} disabled={planBusy}>
                再改改
              </Button>
            </div>
          )}
        </PanelCard>
      )}

      {planStage === 'proposal' && proposal && (
        <PanelCard testId="plan-proposal" className="flex flex-col gap-2.5">
          <h3 className="text-card-title text-ink">{proposal.title}</h3>
          <p className="text-body-md text-ink">{proposal.description}</p>
          <p className="text-label-sm text-muted">
            最小动作：<span className="text-ink">{proposal.miniAction ?? '未定'}</span>
          </p>
          <p className="text-label-sm text-muted">
            锚点：<span className="text-ink">{proposal.anchor ?? '未定'}</span>
          </p>
          {proposal.willArchive && (
            <p className="text-label-sm text-muted">
              将归档当前目标《{proposal.willArchive.title}》并创建新目标
            </p>
          )}
          {planFailureBlock}
          <div className="flex items-center gap-2.5">
            <Button variant="pill" size="pill-sm" onClick={() => void execute()} disabled={planBusy}>
              确认执行
            </Button>
            <Button variant="pill-outline" size="pill-sm" onClick={backToInput} disabled={planBusy}>
              取消
            </Button>
          </div>
        </PanelCard>
      )}

      {planStage === 'done' && (
        <PanelCard testId="plan-done" className="flex flex-col gap-2.5">
          <p className="text-body-md text-ink">{EXECUTED}</p>
          <div>
            <Button variant="pill-outline" size="pill-sm" onClick={resetPlan}>
              返回对话
            </Button>
          </div>
        </PanelCard>
      )}
    </div>
  )
}
