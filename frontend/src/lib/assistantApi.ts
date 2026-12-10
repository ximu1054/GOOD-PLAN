import type { components } from './api-schema'
import { archiveGoal, createGoal, type GoalPayload } from './goalsApi'

// 类型只来自后端生成物（api-type-alignment）：禁止手写推送体字段
export type AssistantTurn = components['schemas']['AssistantTurn']
export type AssistantFrame = components['schemas']['AssistantFrame']
export type PlanProposalData = components['schemas']['PlanProposalResponse']

/** 失败文案固定句式（并行契约 5.2），三种失败情形共用 */
const FAILURE = '发送失败，请重试'
const FRAME_CHUNK = 'chunk'
const FRAME_END = 'end'
const LINE_PREFIX = 'data:'
const FRAME_BREAK = '\n\n'

/** 一轮回复的结果（add-plan-intent-offer）：planOffer 取自收尾帧生成物字段，前端据此画询问按钮 */
export type AssistantReplyResult = { planOffer: boolean }

/**
 * 向助手发问并把逐帧到达的文本增量回调出去。
 * 用 fetch + getReader 而非 EventSource：后者只支持 GET，会把对话历史塞进 URL。
 * skipPlanIntent=true（"不用，就聊聊"重发）跳过计划意图识别。
 */
export async function askAssistant(
  message: string,
  history: AssistantTurn[],
  onChunk: (text: string) => void,
  skipPlanIntent = false,
): Promise<AssistantReplyResult> {
  try {
    const res = await fetch('/api/home/assistant/reply', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ message, history, skipPlanIntent }),
    })
    if (!res.ok || !res.body) throw new Error(FAILURE)

    const reader = res.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    let ended = false
    let planOffer = false

    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      // 半帧缓冲：只处理已按空行闭合的帧，其余留在 buffer 里等下一块
      let cut = buffer.indexOf(FRAME_BREAK)
      while (cut >= 0) {
        const rawFrame = buffer.slice(0, cut)
        buffer = buffer.slice(cut + FRAME_BREAK.length)
        const parsed = consumeFrame(rawFrame, onChunk)
        if (parsed.ended) ended = true
        if (parsed.planOffer) planOffer = true
        cut = buffer.indexOf(FRAME_BREAK)
      }
    }

    // 没收到 end 帧就结束 = 流被截断，半句留给调用方展示，整体按失败处理
    if (!ended) throw new Error(FAILURE)
    return { planOffer }
  } catch {
    throw new Error(FAILURE)
  }
}

/** 解析一帧：只认 data: 行，未知 type 忽略不报错。返回是否收到结束帧与 planOffer 标记。 */
function consumeFrame(
  rawFrame: string,
  onChunk: (text: string) => void,
): { ended: boolean; planOffer: boolean } {
  let ended = false
  let planOffer = false
  for (const line of rawFrame.split('\n')) {
    if (!line.startsWith(LINE_PREFIX)) continue
    let frame: AssistantFrame
    try {
      frame = JSON.parse(line.slice(LINE_PREFIX.length)) as AssistantFrame
    } catch {
      continue // 帧内容不可解析时跳过，不中断整轮
    }
    if (frame.type === FRAME_END) {
      ended = true
      if (frame.planOffer === true) planOffer = true
    } else if (frame.type === FRAME_CHUNK && frame.text) {
      onChunk(frame.text)
    }
  }
  return { ended, planOffer }
}

/**
 * 计划草案（add-case-grounded-plan-flow）：帧契约与 reply 一致，流式消费逻辑同 askAssistant
 * （DRY 第二次出现容忍重复，帧解析复用 consumeFrame）；只读不写库。
 */
export async function requestPlanDraft(
  goalText: string,
  onChunk: (text: string) => void,
): Promise<void> {
  try {
    const res = await fetch('/api/home/assistant/plan/draft', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ goalText }),
    })
    if (!res.ok || !res.body) throw new Error(FAILURE)

    const reader = res.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    let ended = false

    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      // 半帧缓冲：只处理已按空行闭合的帧，其余留在 buffer 里等下一块
      let cut = buffer.indexOf(FRAME_BREAK)
      while (cut >= 0) {
        const rawFrame = buffer.slice(0, cut)
        buffer = buffer.slice(cut + FRAME_BREAK.length)
        if (consumeFrame(rawFrame, onChunk).ended) ended = true
        cut = buffer.indexOf(FRAME_BREAK)
      }
    }

    // 没收到 end 帧就结束 = 流被截断，半句留给调用方展示，整体按失败处理
    if (!ended) throw new Error(FAILURE)
  } catch {
    throw new Error(FAILURE)
  }
}

/** 计划提案：把确认后的计划转结构化目标字段 + 归档提示；只读不写库。 */
export async function requestPlanProposal(
  goalText: string,
  planText: string,
): Promise<PlanProposalData> {
  let res: Response
  try {
    res = await fetch('/api/home/assistant/plan/proposal', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ goalText, planText }),
    })
  } catch {
    throw new Error(FAILURE)
  }
  if (!res.ok) throw new Error(FAILURE)
  return res.json()
}

/** 半落地提示（design 第 5 节）：归档已成功而创建失败，重试只补创建 */
export const ARCHIVE_THEN_CREATE_FAILURE = '已归档旧目标但创建失败，请重试创建'

/**
 * 执行编排（add-case-grounded-plan-flow T6）：第二次确认后先归档旧 active 目标（若有）再创建新目标，
 * 复用既有 goals 接口，不新造写库端点；归档不删打卡（断签无损由后端保证）。
 * archiveId=null 表示无需归档（无 active 目标，或归档已成功后的重试创建）。
 */
export async function executePlan(archiveId: number | null, payload: GoalPayload): Promise<void> {
  if (archiveId != null) {
    await archiveGoal(archiveId)
  }
  try {
    await createGoal(payload)
  } catch (error) {
    // 归档已成功而创建失败：不静默半落地，给可行动提示；调用方据此重试只补创建
    if (archiveId != null) throw new Error(ARCHIVE_THEN_CREATE_FAILURE)
    throw error
  }
}
