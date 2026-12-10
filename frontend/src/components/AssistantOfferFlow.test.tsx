import { render, screen, fireEvent, act } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { AssistantPage } from './AssistantPage'
import { askAssistant, requestPlanDraft } from '@/lib/assistantApi'

vi.mock('@/lib/assistantApi', () => ({
  askAssistant: vi.fn(),
  requestPlanDraft: vi.fn(),
  requestPlanProposal: vi.fn(),
  executePlan: vi.fn(),
  ARCHIVE_THEN_CREATE_FAILURE: '已归档旧目标但创建失败，请重试创建',
}))

const FIRST = 1100
const CHAR = 55
const PAUSE = 260
const OFFER = '看起来你想定个计划，要我帮你做一份吗？'
const PLAN_PHRASE = '帮我制定一份每天阅读的计划'

/** 模拟后端识别为计划意图：推问话 + 收尾 planOffer=true */
function offerStream() {
  vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
    onChunk(OFFER)
    return { planOffer: true }
  })
}

/** 模拟普通回复：无 offer 标记 */
function plainStream(text = '好。') {
  vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
    onChunk(text)
    return { planOffer: false }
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

async function finishTyping() {
  await settle()
  tick(FIRST + 200 * CHAR + 20 * PAUSE)
}

function send(message: string) {
  fireEvent.change(screen.getByLabelText('想问的内容'), { target: { value: message } })
  fireEvent.click(screen.getByRole('button', { name: '发送' }))
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('AssistantPage 意图询问（add-plan-intent-offer T4）', () => {
  it('输入行只剩输入框与发送，无制定计划按钮', () => {
    render(<AssistantPage />)
    expect(screen.getByLabelText('想问的内容')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '发送' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '制定计划' })).not.toBeInTheDocument()
  })

  it('offer 回复吐完后出现好/不用两按钮', async () => {
    offerStream()
    render(<AssistantPage />)
    send(PLAN_PHRASE)
    await finishTyping()

    expect(screen.getByText(OFFER)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '好，做计划' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '不用，就聊聊' })).toBeInTheDocument()
  })

  it('吐字未结束时 offer 按钮禁用，吐完恢复', async () => {
    offerStream()
    render(<AssistantPage />)
    send(PLAN_PHRASE)
    await settle()

    // 请求已结束但文字仍在吐：按钮已渲染但禁用
    expect(screen.getByRole('button', { name: '好，做计划' })).toBeDisabled()
    expect(screen.getByRole('button', { name: '不用，就聊聊' })).toBeDisabled()

    tick(FIRST + 200 * CHAR + 20 * PAUSE)
    expect(screen.getByRole('button', { name: '好，做计划' })).not.toBeDisabled()
  })

  it('点好进入计划输入态且原话预填，零额外请求', async () => {
    offerStream()
    render(<AssistantPage />)
    send(PLAN_PHRASE)
    await finishTyping()
    fireEvent.click(screen.getByRole('button', { name: '好，做计划' }))

    const goalInput = screen.getByLabelText('想追的目标') as HTMLInputElement
    expect(goalInput.value).toBe(PLAN_PHRASE)
    expect(screen.queryByRole('button', { name: '好，做计划' })).not.toBeInTheDocument()
    expect(askAssistant).toHaveBeenCalledTimes(1)
    expect(requestPlanDraft).not.toHaveBeenCalled()
  })

  it('点不用带 skip 重发原话：用户消息不重复、问话留历史、按钮消失', async () => {
    offerStream()
    render(<AssistantPage />)
    send(PLAN_PHRASE)
    await finishTyping()

    plainStream('今天状态不好就用最小动作顶着：「背 5 个单词」。')
    fireEvent.click(screen.getByRole('button', { name: '不用，就聊聊' }))
    await settle()

    expect(askAssistant).toHaveBeenCalledTimes(2)
    const second = vi.mocked(askAssistant).mock.calls[1]
    expect(second[0]).toBe(PLAN_PHRASE)
    expect(second[3]).toBe(true)
    // 历史不含 offer 行与本轮提问
    expect(second[1]).toEqual([])
    expect(screen.getAllByText(PLAN_PHRASE)).toHaveLength(1)
    expect(screen.getByText(OFFER)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '不用，就聊聊' })).not.toBeInTheDocument()

    await finishTyping()
    expect(screen.getByText('今天状态不好就用最小动作顶着：「背 5 个单词」。')).toBeInTheDocument()
  })

  it('普通回复不出现 offer 按钮', async () => {
    plainStream()
    render(<AssistantPage />)
    send('今天太累了')
    await finishTyping()

    expect(screen.queryByRole('button', { name: '好，做计划' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '不用，就聊聊' })).not.toBeInTheDocument()
  })

  it('decline 重发失败后重试：仍带 skip、历史不含本轮提问（审查 M1）', async () => {
    offerStream()
    render(<AssistantPage />)
    send(PLAN_PHRASE)
    await finishTyping()

    // decline 后的重发失败
    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk('半句。')
      throw new Error('发送失败，请重试')
    })
    fireEvent.click(screen.getByRole('button', { name: '不用，就聊聊' }))
    await settle()
    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()

    // 重试：仍带 skip=true，历史不含本轮提问行（offer 行留屏上但不进历史）
    plainStream('好。')
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    await settle()

    expect(askAssistant).toHaveBeenCalledTimes(3)
    const third = vi.mocked(askAssistant).mock.calls[2]
    expect(third[0]).toBe(PLAN_PHRASE)
    expect(third[3]).toBe(true)
    expect(third[1]).toEqual([])
    expect(screen.getAllByText(PLAN_PHRASE)).toHaveLength(1)

    await finishTyping()
    expect(screen.getByText('好。')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '好，做计划' })).not.toBeInTheDocument()
  })

  it('offer 轮失败重试不带 skip：重试后再判为计划意图则按钮再现（design 3.6）', async () => {
    vi.mocked(askAssistant).mockRejectedValue(new Error('发送失败，请重试'))
    render(<AssistantPage />)
    send(PLAN_PHRASE)
    await settle()
    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()

    offerStream()
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    await finishTyping()

    const second = vi.mocked(askAssistant).mock.calls[1]
    expect(second[3]).toBe(false)
    expect(screen.getByRole('button', { name: '好，做计划' })).toBeInTheDocument()
  })
})