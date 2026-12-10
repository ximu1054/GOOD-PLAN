import { render, screen, fireEvent, act } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { AssistantPage } from './AssistantPage'
import { renderInMain, withScrollGeometry } from '../testHelpers'
import {
  askAssistant,
  requestPlanDraft,
  requestPlanProposal,
  executePlan,
} from '@/lib/assistantApi'
import type { PlanProposalData } from '@/lib/assistantApi'

vi.mock('@/lib/assistantApi', () => ({
  askAssistant: vi.fn(),
  requestPlanDraft: vi.fn(),
  requestPlanProposal: vi.fn(),
  executePlan: vi.fn(),
  ARCHIVE_THEN_CREATE_FAILURE: '已归档旧目标但创建失败，请重试创建',
}))

/** 与 AssistantPage 的排播常量同取值（design 3.4） */
const FIRST = 1100
const CHAR = 55
const PAUSE = 260

const DRAFT_TEXT = '先翻开书只读一段。把它钉在睡前坐到床上之后。断了不算输，回来接着算。'
const OFFER = '看起来你想定个计划，要我帮你做一份吗？'
const GOAL_PHRASE = '我想养成阅读习惯'

const PROPOSAL: PlanProposalData = {
  title: '每天读一段书',
  description: '睡前读一段',
  miniAction: '翻开书只读一段',
  anchor: '睡前坐到床上之后',
  willArchive: { id: 1, title: '每天背单词' },
}

/** 草案流秒回：请求结束前所有分段已到 */
function streamedDraft(text = DRAFT_TEXT) {
  vi.mocked(requestPlanDraft).mockImplementation(async (_goal, onChunk) => {
    onChunk(text)
  })
}

async function settle() {
  await act(async () => {})
}

function tick(ms: number) {
  act(() => {
    vi.advanceTimersByTime(ms)
  })
}

/** 把草案排播跑到彻底结束 */
async function finishTyping() {
  await settle()
  tick(FIRST + 200 * CHAR + 20 * PAUSE)
}

/** 经意图询问进入计划输入态（T4：「制定计划」按钮已移除，入口改为 offer 确认）；返回渲染容器供滚动类用例取 main */
async function enterPlanInput() {
  vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
    onChunk(OFFER)
    return { planOffer: true }
  })
  const view = renderInMain(<AssistantPage />)
  fireEvent.change(screen.getByLabelText('想问的内容'), { target: { value: GOAL_PHRASE } })
  fireEvent.click(screen.getByRole('button', { name: '发送' }))
  await finishTyping()
  fireEvent.click(screen.getByRole('button', { name: '好，做计划' }))
  return view
}

/** 走到「草案已吐完、确认卡片可见」；返回渲染容器供滚动类用例取 main */
async function toDraftReady() {
  streamedDraft()
  const view = await enterPlanInput()
  fireEvent.click(screen.getByRole('button', { name: '生成草案' }))
  await finishTyping()
  return view
}

/** 走到「提案卡片可见」；返回渲染容器供滚动类用例取 main */
async function toProposalReady(proposal: PlanProposalData = PROPOSAL) {
  const view = await toDraftReady()
  vi.mocked(requestPlanProposal).mockResolvedValue(proposal)
  fireEvent.click(screen.getByRole('button', { name: '确认计划' }))
  await settle()
  return view
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('AssistantPage 计划流程（T5：两段确认）', () => {
  it('意图询问确认后进入输入态，原话预填且未发生成请求', async () => {
    await enterPlanInput()

    expect((screen.getByLabelText('想追的目标') as HTMLInputElement).value).toBe(GOAL_PHRASE)
    expect(screen.getByRole('button', { name: '生成草案' })).toBeInTheDocument()
    expect(requestPlanDraft).not.toHaveBeenCalled()
    expect(requestPlanProposal).not.toHaveBeenCalled()
  })

  it('空目标就地提示且不发生成请求', async () => {
    await enterPlanInput()
    fireEvent.change(screen.getByLabelText('想追的目标'), { target: { value: '' } })
    fireEvent.click(screen.getByRole('button', { name: '生成草案' }))

    expect(screen.getByText('请填写目标内容')).toBeInTheDocument()
    expect(requestPlanDraft).not.toHaveBeenCalled()
  })

  it('草案逐字上屏，吐完才出现确认卡片', async () => {
    streamedDraft()
    await enterPlanInput()
    fireEvent.click(screen.getByRole('button', { name: '生成草案' }))
    await settle()

    expect(requestPlanDraft).toHaveBeenCalledWith(GOAL_PHRASE, expect.any(Function))
    // 思考期：只有等待提示，没有正文与确认按钮
    expect(screen.getByText('正在想…')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '确认计划' })).not.toBeInTheDocument()

    tick(FIRST)
    expect(screen.getByText('先')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '确认计划' })).not.toBeInTheDocument()
    tick(CHAR)
    expect(screen.getByText('先翻')).toBeInTheDocument()

    tick(200 * CHAR + 20 * PAUSE)
    expect(screen.getByText(DRAFT_TEXT)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '确认计划' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '再改改' })).toBeInTheDocument()
  })

  /**
   * T2 真机实测：草案上屏后画面距底仍差 41px，草案卡底边越过 dock 顶。
   * 原因不是锚点位置，而是跟随副作用只听 turns/failed，而草案文案走的是 planText——
   * 不补这个依赖，计划分支永远不会跟。（跟到底的机制同 T3：推滚动容器到 scrollHeight）
   */
  it('草案逐字上屏期间也把内容区推到最底', async () => {
    const { host } = await enterPlanInput()
    const geo = withScrollGeometry(host, 2400)
    geo.setScrollTop(0)

    streamedDraft()
    fireEvent.click(screen.getByRole('button', { name: '生成草案' }))
    await finishTyping()

    expect(geo.scrollTop()).toBe(geo.maxScroll())
  })

  it('确认计划后展示提案卡片：四字段 + 归档提示 + 确认执行/取消', async () => {
    await toProposalReady()

    expect(requestPlanProposal).toHaveBeenCalledWith('我想养成阅读习惯', DRAFT_TEXT)
    expect(screen.getByText('每天读一段书')).toBeInTheDocument()
    expect(screen.getByText('睡前读一段')).toBeInTheDocument()
    expect(screen.getByText('翻开书只读一段')).toBeInTheDocument()
    expect(screen.getByText('睡前坐到床上之后')).toBeInTheDocument()
    expect(screen.getByText('将归档当前目标《每天背单词》并创建新目标')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '确认执行' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '取消' })).toBeInTheDocument()
  })

  it('无 active 目标时不出现归档提示', async () => {
    await toProposalReady({ ...PROPOSAL, willArchive: null })

    expect(screen.queryByText(/将归档当前目标/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '确认执行' })).toBeInTheDocument()
  })

  it('miniAction/anchor 为 null 时显示未定', async () => {
    await toProposalReady({ ...PROPOSAL, miniAction: null, anchor: null })

    expect(screen.getAllByText('未定')).toHaveLength(2)
  })

  it('提案卡片出现时没有任何写库调用（无自动执行）', async () => {
    await toProposalReady()

    expect(executePlan).not.toHaveBeenCalled()
  })

  it('取消回输入态，不写库', async () => {
    await toProposalReady()
    fireEvent.click(screen.getByRole('button', { name: '取消' }))

    expect(screen.getByLabelText('想追的目标')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '确认执行' })).not.toBeInTheDocument()
    expect(executePlan).not.toHaveBeenCalled()
  })

  it('再改改回输入态且目标文本保留可编辑，不写库', async () => {
    await toDraftReady()
    fireEvent.click(screen.getByRole('button', { name: '再改改' }))

    const input = screen.getByLabelText('想追的目标') as HTMLInputElement
    expect(input.value).toBe('我想养成阅读习惯')
    expect(screen.queryByRole('button', { name: '确认计划' })).not.toBeInTheDocument()
    expect(requestPlanProposal).not.toHaveBeenCalled()
    expect(executePlan).not.toHaveBeenCalled()
  })

  it('确认卡片只用既有 token 与七级字阶', async () => {
    await toProposalReady()

    const planCard = screen.getByTestId('plan-proposal')
    expect(planCard.className).toMatch(/rounded-card/)
    expect(planCard.className).toMatch(/bg-card/)
    expect(planCard.className).toMatch(/border-hairline/)
    // 计划流程全部字号类只允许七级语义字号
    const classes = Array.from(document.body.querySelectorAll('[class]'))
      .flatMap((el) => Array.from(el.classList))
      .filter((cls) => cls.startsWith('text-'))
    const allowed = new Set([
      'text-hero', 'text-metric', 'text-card-title', 'text-body-md',
      'text-label-lg', 'text-label-sm', 'text-mono-sm',
      'text-ink', 'text-on-ink', 'text-muted',
    ])
    for (const cls of classes) {
      expect(allowed.has(cls)).toBe(true)
    }
  })
})

describe('AssistantPage 执行编排（T6：第二次确认后才写库）', () => {
  const PAYLOAD = {
    title: PROPOSAL.title,
    description: PROPOSAL.description,
    miniAction: PROPOSAL.miniAction,
    anchor: PROPOSAL.anchor,
  }

  it('确认执行：willArchive 非空时以归档 id + 四字段调编排，成功后展示完成态', async () => {
    await toProposalReady()
    vi.mocked(executePlan).mockResolvedValue(undefined)
    fireEvent.click(screen.getByRole('button', { name: '确认执行' }))
    await settle()

    expect(executePlan).toHaveBeenCalledTimes(1)
    expect(executePlan).toHaveBeenCalledWith(1, PAYLOAD)
    expect(screen.getByText('新目标已创建。')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '返回对话' })).toBeInTheDocument()
  })

  it('确认执行：willArchive 为空时仅创建（archiveId=null）', async () => {
    await toProposalReady({ ...PROPOSAL, willArchive: null })
    vi.mocked(executePlan).mockResolvedValue(undefined)
    fireEvent.click(screen.getByRole('button', { name: '确认执行' }))
    await settle()

    expect(executePlan).toHaveBeenCalledWith(null, PAYLOAD)
  })

  it('归档成功而创建失败：提示重试创建，重试只补创建不重复归档', async () => {
    await toProposalReady()
    vi.mocked(executePlan).mockRejectedValueOnce(new Error('已归档旧目标但创建失败，请重试创建'))
    fireEvent.click(screen.getByRole('button', { name: '确认执行' }))
    await settle()

    expect(screen.getByText('已归档旧目标但创建失败，请重试创建')).toBeInTheDocument()
    expect(screen.queryByText('新目标已创建。')).not.toBeInTheDocument()

    vi.mocked(executePlan).mockResolvedValueOnce(undefined)
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    await settle()

    expect(executePlan).toHaveBeenCalledTimes(2)
    // 重试只补创建：archiveId 传 null，不重复归档
    expect(executePlan).toHaveBeenLastCalledWith(null, PAYLOAD)
    expect(screen.getByText('新目标已创建。')).toBeInTheDocument()
  })

  /**
   * 审查 B1：`execute()` 失败分支只改 `planFailed`，turns / failed / planText / planStage 一个都没变。
   * 而这条提示是「旧目标已归档、新目标没建成」——用户必须看见它，不能靠下一拍碰巧补上。
   */
  it('执行失败块出现时也把内容区推到底', async () => {
    const { host } = await toProposalReady()
    const geo = withScrollGeometry(host, 3000)
    geo.setScrollTop(0)

    vi.mocked(executePlan).mockRejectedValueOnce(new Error('已归档旧目标但创建失败，请重试创建'))
    fireEvent.click(screen.getByRole('button', { name: '确认执行' }))
    await settle()

    expect(screen.getByText('已归档旧目标但创建失败，请重试创建')).toBeInTheDocument()
    expect(geo.scrollTop()).toBe(geo.maxScroll())
  })

  /**
   * 审查 B2：豁免此前只能由 `send()` 复位，而计划流程里没有 chat 输入框——
   * 用户上翻后点「好，做计划」，计划卡出现在视口下方且永不跟随，只能自己滚到距底 2px 内才能解锁。
   */
  it('用户上翻后进入计划流程，输入卡出现时仍推到底', async () => {
    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk(OFFER)
      return { planOffer: true }
    })
    const { host } = renderInMain(<AssistantPage />)
    const geo = withScrollGeometry(host, 2000)

    fireEvent.change(screen.getByLabelText('想问的内容'), { target: { value: GOAL_PHRASE } })
    fireEvent.click(screen.getByRole('button', { name: '发送' }))
    await finishTyping()

    // 用户往上翻：距底 500px（远大于容差），并上报一次滚动
    geo.setScrollTop(geo.maxScroll() - 500)
    fireEvent.scroll(host)

    fireEvent.click(screen.getByRole('button', { name: '好，做计划' }))

    expect(screen.getByLabelText('想追的目标')).toBeInTheDocument()
    expect(geo.scrollTop()).toBe(geo.maxScroll())
  })

  it('归档失败：提示归档错误，重试仍从归档开始', async () => {
    await toProposalReady()
    vi.mocked(executePlan).mockRejectedValueOnce(new Error('归档失败，请重试'))
    fireEvent.click(screen.getByRole('button', { name: '确认执行' }))
    await settle()

    expect(screen.getByText('归档失败，请重试')).toBeInTheDocument()

    vi.mocked(executePlan).mockResolvedValueOnce(undefined)
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    await settle()

    expect(executePlan).toHaveBeenLastCalledWith(1, PAYLOAD)
  })

  it('未点确认执行前零写库；取消后也不写', async () => {
    await toProposalReady()
    expect(executePlan).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: '取消' }))
    expect(executePlan).not.toHaveBeenCalled()
  })
})

describe('AssistantPage 计划流程失败与跨模式隔离（审查 M1/M3 修复）', () => {
  it('chat 失败后进入计划流程，chat 重试按钮不可达（不串扰排播链）', async () => {
    vi.mocked(askAssistant).mockRejectedValue(new Error('发送失败，请重试'))
    render(<AssistantPage />)
    fireEvent.change(screen.getByLabelText('想问的内容'), { target: { value: '太累了' } })
    fireEvent.click(screen.getByRole('button', { name: '发送' }))
    await settle()
    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()

    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk(OFFER)
      return { planOffer: true }
    })
    fireEvent.change(screen.getByLabelText('想问的内容'), { target: { value: GOAL_PHRASE } })
    fireEvent.click(screen.getByRole('button', { name: '发送' }))
    await finishTyping()
    fireEvent.click(screen.getByRole('button', { name: '好，做计划' }))

    // 计划流程激活时 chat 失败块不渲染，重试不可点
    expect(screen.queryByRole('button', { name: '重试' })).not.toBeInTheDocument()
  })

  it('草案中途失败：半句补齐、失败块出现、确认按钮不出现', async () => {
    vi.mocked(requestPlanDraft).mockImplementation(async (_goal, onChunk) => {
      onChunk('半句。')
      throw new Error('发送失败，请重试')
    })
    await enterPlanInput()
    fireEvent.click(screen.getByRole('button', { name: '生成草案' }))
    await settle()

    expect(screen.getByText('半句。')).toBeInTheDocument()
    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '确认计划' })).not.toBeInTheDocument()
    expect(screen.queryByText('正在想…')).not.toBeInTheDocument()
  })

  it('草案零文本失败：不残留等待提示', async () => {
    vi.mocked(requestPlanDraft).mockRejectedValue(new Error('发送失败，请重试'))
    await enterPlanInput()
    fireEvent.click(screen.getByRole('button', { name: '生成草案' }))
    await settle()

    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()
    expect(screen.queryByText('正在想…')).not.toBeInTheDocument()
  })

  it('草案失败后重试成功：只留全新文本，不残留旧半句', async () => {
    vi.mocked(requestPlanDraft).mockImplementation(async (_goal, onChunk) => {
      onChunk('半句。')
      throw new Error('发送失败，请重试')
    })
    await enterPlanInput()
    fireEvent.click(screen.getByRole('button', { name: '生成草案' }))
    await settle()

    streamedDraft()
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    await finishTyping()

    expect(requestPlanDraft).toHaveBeenCalledTimes(2)
    expect(screen.getByText(DRAFT_TEXT)).toBeInTheDocument()
    expect(screen.queryByText('半句。')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '确认计划' })).toBeInTheDocument()
  })
})