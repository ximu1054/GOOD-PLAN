import { render, screen, fireEvent, act } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { AssistantPage } from './AssistantPage'
import { renderInMain, withScrollGeometry } from '../testHelpers'
import { askAssistant, type AssistantTurn } from '@/lib/assistantApi'

vi.mock('@/lib/assistantApi', () => ({ askAssistant: vi.fn() }))

const GUIDE = '说说你要追的目标，或者哪里卡住了。'
const EMPTY_HINT = '请填写要问的内容'

/** 与 AssistantPage 的排播常量同取值（design 3.4，T19 调整后的思考期与吐字速度） */
const FIRST = 1100
const CHAR = 55
const PAUSE = 260

function input() {
  return screen.getByLabelText('想问的内容') as HTMLInputElement
}

/** 挂起的流：只回调文本，不自行结束，便于断言在途态 */
function hangingStream() {
  let push: (text: string) => void = () => {}
  vi.mocked(askAssistant).mockImplementation((_m, _h, onChunk) => {
    push = onChunk
    return new Promise<{ planOffer: boolean }>(() => {})
  })
  return { push: (text: string) => act(() => push(text)) }
}

/** 模拟后端秒回：请求结束前就把所有分段推到前端（当前实测整轮 ≈250ms 就全部到达） */
function streamed(chunks: string[]) {
  vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
    chunks.forEach((chunk) => onChunk(chunk))
    return { planOffer: false }
  })
}

/** 让 mock 内的 await 落地：请求态复位、chunk 已全部入队 */
async function settle() {
  await act(async () => {})
}

function tick(ms: number) {
  act(() => {
    vi.advanceTimersByTime(ms)
  })
}

/** 把本轮排播跑到彻底结束 */
async function finishTyping() {
  await settle()
  tick(FIRST + 200 * CHAR + 20 * PAUSE)
}

function question(text: string) {
  fireEvent.change(input(), { target: { value: text } })
  fireEvent.click(screen.getByRole('button', { name: '发送' }))
}

function sendButton() {
  return screen.getByRole('button', { name: '发送' })
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('AssistantPage', () => {
  it('首屏为空态且挂载未发请求', () => {
    render(<AssistantPage />)
    expect(screen.getByText(GUIDE)).toBeInTheDocument()
    expect(askAssistant).not.toHaveBeenCalled()
  })

  it('空输入就地提示且不发请求', () => {
    render(<AssistantPage />)
    fireEvent.click(sendButton())
    expect(screen.getByText(EMPTY_HINT)).toBeInTheDocument()
    expect(askAssistant).not.toHaveBeenCalled()
  })

  it('发送后立即上屏用户消息与助手占位', async () => {
    hangingStream()
    render(<AssistantPage />)
    question('从哪开始')
    expect(screen.getByText('从哪开始')).toBeInTheDocument()
    expect(screen.getByText('正在想…')).toBeInTheDocument()
    expect(screen.queryByText(GUIDE)).not.toBeInTheDocument()
  })

  it('输入框回车也能提交', () => {
    hangingStream()
    render(<AssistantPage />)
    fireEvent.change(input(), { target: { value: '这周做得怎么样' } })
    fireEvent.keyDown(input(), { key: 'Enter' })
    expect(askAssistant).toHaveBeenCalledTimes(1)
    expect(vi.mocked(askAssistant).mock.calls[0][0]).toBe('这周做得怎么样')
  })

  it('等待提示沿用已有的加载呼吸', async () => {
    hangingStream()
    render(<AssistantPage />)
    question('从哪开始')

    const pending = screen.getByText('正在想…')
    expect(pending.className).toMatch(/animate-pulse/)
  })

  it('第一个字上屏之前只显示等待提示', async () => {
    streamed(['第一句。第二句。'])
    render(<AssistantPage />)
    question('从哪开始')
    await settle()

    tick(0)
    expect(screen.getByText('正在想…')).toBeInTheDocument()
    tick(400)
    expect(screen.getByText('正在想…')).toBeInTheDocument()
    expect(screen.queryByText('第')).not.toBeInTheDocument()

    tick(FIRST - 400)
    expect(screen.getByText('第')).toBeInTheDocument()
    expect(screen.queryByText('正在想…')).not.toBeInTheDocument()
  })

  it('文字按节拍逐字增长，句间有呼吸，最终等于完整回复', async () => {
    streamed(['第一句。', '第二句。'])
    render(<AssistantPage />)
    question('这周做得怎么样')
    await settle()

    tick(FIRST)
    expect(screen.getByText('第')).toBeInTheDocument()
    tick(CHAR)
    expect(screen.getByText('第一')).toBeInTheDocument()
    // 第一段共 4 字，末字落在 1100 + 3×55 = 1265ms
    tick(2 * CHAR)
    expect(screen.getByText('第一句。')).toBeInTheDocument()
    // 段间呼吸：再等 200ms（不足 260ms）仍不吐下一段
    tick(PAUSE - 60)
    expect(screen.getByText('第一句。')).toBeInTheDocument()
    tick(60)
    expect(screen.getByText('第一句。第')).toBeInTheDocument()

    tick(20 * CHAR + 20 * PAUSE)
    expect(screen.getByText('第一句。第二句。')).toBeInTheDocument()
  })

  it('文字未吐完前输入仍禁用，吐完才恢复', async () => {
    streamed(['第一句。'])
    render(<AssistantPage />)
    question('从哪开始')
    await settle()

    tick(FIRST)
    expect(input().disabled).toBe(true)
    expect(sendButton()).toBeDisabled()

    tick(FIRST + 20 * CHAR + 20 * PAUSE)
    expect(screen.getByText('第一句。')).toBeInTheDocument()
    expect(input().disabled).toBe(false)
    expect(sendButton()).not.toBeDisabled()
  })

  it('发送在途禁用输入框与发送按钮', () => {
    hangingStream()
    render(<AssistantPage />)
    question('从哪开始')
    expect(askAssistant).toHaveBeenCalledTimes(1)
    expect(input().disabled).toBe(true)
    expect(sendButton()).toBeDisabled()
  })

  it('一轮结束后恢复可用并清空输入框', async () => {
    streamed(['好。'])
    render(<AssistantPage />)
    question('从哪开始')
    expect(input().value).toBe('')
    await finishTyping()
    expect(screen.getByText('好。')).toBeInTheDocument()
    expect(input().disabled).toBe(false)
    expect(sendButton()).not.toBeDisabled()
  })

  it('失败时行内提示并保留半句，用户消息不重复上屏', async () => {
    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk('半句。')
      throw new Error('发送失败，请重试')
    })
    render(<AssistantPage />)
    question('太累了')
    await settle()

    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()
    expect(screen.getByText('半句。')).toBeInTheDocument()
    expect(screen.getAllByText('太累了')).toHaveLength(1)
    expect(input().disabled).toBe(false)
  })

  it('失败时已收到的文字立即补齐，不再慢慢吐', async () => {
    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk('半句还在这里。')
      throw new Error('发送失败，请重试')
    })
    render(<AssistantPage />)
    question('太累了')
    await settle()

    expect(screen.getByText('半句还在这里。')).toBeInTheDocument()
    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()
    expect(screen.queryByText('正在想…')).not.toBeInTheDocument()
  })

  it('一个片段都没收到就失败时不残留等待提示', async () => {
    vi.mocked(askAssistant).mockImplementation(async () => {
      throw new Error('发送失败，请重试')
    })
    render(<AssistantPage />)
    question('太累了')
    await settle()

    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()
    expect(screen.queryByText('正在想…')).not.toBeInTheDocument()
    expect(screen.getByText('太累了')).toBeInTheDocument()
  })

  it('重试用同一句重发且不新增用户消息', async () => {
    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk('半句。')
      throw new Error('发送失败，请重试')
    })
    render(<AssistantPage />)
    question('太累了')
    await settle()
    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()

    streamed(['今天状态不好就用最小动作顶着：「背 5 个单词」。'])
    fireEvent.click(screen.getByRole('button', { name: '重试' }))

    await settle()
    expect(askAssistant).toHaveBeenCalledTimes(2)
    expect(vi.mocked(askAssistant).mock.calls[1][0]).toBe('太累了')
    expect(screen.getAllByText('太累了')).toHaveLength(1)
  })

  it('重试成功后助手气泡只留新的完整回复', async () => {
    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk('半句。')
      throw new Error('发送失败，请重试')
    })
    render(<AssistantPage />)
    question('太累了')
    await settle()

    streamed(['今天状态不好就用最小动作顶着：「背 5 个单词」。'])
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    await finishTyping()

    expect(
      screen.getByText('今天状态不好就用最小动作顶着：「背 5 个单词」。'),
    ).toBeInTheDocument()
    expect(screen.queryByText('半句。')).not.toBeInTheDocument()
  })

  it('重试的 history 不带本轮提问', async () => {
    streamed(['第一答。'])
    render(<AssistantPage />)
    question('从哪开始')
    await finishTyping()

    vi.mocked(askAssistant).mockImplementation(async (_m, _h, onChunk) => {
      onChunk('半句。')
      throw new Error('发送失败，请重试')
    })
    question('半小时')
    await settle()
    expect(screen.getByText('发送失败，请重试')).toBeInTheDocument()

    vi.mocked(askAssistant).mockImplementation(async () => ({ planOffer: false }))
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    await settle()

    expect(askAssistant).toHaveBeenCalledTimes(3)
    expect(vi.mocked(askAssistant).mock.calls[2][1]).toEqual([
      { role: 'user', text: '从哪开始' },
      { role: 'assistant', text: '第一答。' },
    ])
  })

  it('第二轮把上一轮问答作为历史带上', async () => {
    streamed(['你每天大概能留出多少时间？'])
    render(<AssistantPage />)
    question('从哪开始')
    await finishTyping()

    question('半小时')
    await settle()
    expect(askAssistant).toHaveBeenCalledTimes(2)
    const history = vi.mocked(askAssistant).mock.calls[1][1] as AssistantTurn[]
    expect(history).toEqual([
      { role: 'user', text: '从哪开始' },
      { role: 'assistant', text: '你每天大概能留出多少时间？' },
    ])
  })

  it('页面文本不出现被禁措辞', async () => {
    streamed(['睡前把手机放到门外近 7 天打卡 3 / 7 天。'])
    const { container } = render(<AssistantPage />)
    question('这周做得怎么样')
    await finishTyping()
    const text = container.textContent ?? ''
    expect(text).toContain('近 7 天打卡 3 / 7 天')
    expect(text).not.toContain('漏')
    expect(text).not.toContain('连续')
    expect(text).not.toContain('streak')
  })

  // ---------- 滚动锚点位置（fix-assistant-thread-autoscroll T3） ----------

  /**
   * 真机实测（T7）：`scrollIntoView` 对齐的是锚点本身，而内容区给 dock 预留的 112px 留白
   * 在锚点之后——所以贴到锚点时输入行仍然压在 dock 下面（实测 gapToBottom 131~151、
   * inputClipped 恒为 true）。真正的“跟到底”必须是把滚动容器推到 scrollHeight。
   */
  it('跟随把内容区推到最底', async () => {
    streamed(['先把这一段写得足够长，让内容高过一屏，再看画面会不会跟到最底下。'])
    const { host } = renderInMain(<AssistantPage />)
    const geo = withScrollGeometry(host, 2000)

    question('有没有复盘经验')
    await finishTyping()

    // 断“已贴底”这个行为，而不是断实现写了哪个表达式（浏览器会把写入钳到 maxScroll）
    expect(geo.scrollTop()).toBe(geo.maxScroll())
  })

  /**
   * 跟到底不能变成“把用户强行拽回去”。
   * 贴底判定走滚动容器（经 closest('main') 取）的 scroll 事件：
   * 离开底部超过一行高视为用户在翻看→暂停跟随；主动推进对话视为新意图→恢复跟随。
   */
  it('用户向上翻看历史时不硬拉回，发新提问恢复跟随', async () => {
    streamed(['这一句足够长，够我们在中途模拟一次用户向上翻看，看看画面会不会被硬拽回去。'])
    const { host } = renderInMain(<AssistantPage />)
    const geo = withScrollGeometry(host, 2000)

    question('有没有复盘经验')
    tick(FIRST)
    expect(geo.scrollTop()).toBe(geo.maxScroll())

    // 用户往上翻：离开底部 500px（远大于容差），并上报一次滚动
    geo.setScrollTop(geo.maxScroll() - 500)
    fireEvent.scroll(host)
    const parked = geo.scrollTop()

    // 本轮剩下的字走完：豁免对整轮持续有效，不会在结尾补一次拽回
    await finishTyping()
    expect(geo.scrollTop()).toBe(parked)

    // 发新提问：视为新意图，恢复跟随（吐字期间输入框禁用，必须等本轮完才能发）
    question('半小时')
    tick(FIRST + 20 * CHAR)
    expect(geo.scrollTop()).toBe(geo.maxScroll())
  })

  /**
   * 审查 A1：写入 scrollHeight 会被浏览器钳到 maxScroll，而下一拍上屏又让内容长高一行——
   * 此时浏览器会自己派发一次 scroll 事件，gap 恰好等于这一行高。
   * 容差若只给 2px，判定会把“内容长高”当成“用户在翻”，从此静默停止跟随（旧缺陷以新形式复活）。
   */
  it('内容变高一行时，不被误判成用户上翻', async () => {
    const { host } = renderInMain(<AssistantPage />)
    const geo = withScrollGeometry(host, 2000)

    const stream = hangingStream()
    question('有没有复盘经验')
    stream.push('这一句会分几拍走完，用来观察内容变高时贴底判定会不会自己翻车。')
    tick(FIRST + 5 * CHAR)
    expect(geo.scrollTop()).toBe(geo.maxScroll())

    // 内容又长高一行（24px），浏览器重新派发一次 scroll：此刻 gap = 24
    geo.grow(24)
    fireEvent.scroll(host)

    tick(5 * CHAR)
    expect(geo.scrollTop()).toBe(geo.maxScroll())
  })

  it('面板卸载后不再监听滚动容器', async () => {
    streamed(['随便一句。'])
    const { host, unmount } = renderInMain(<AssistantPage />)
    const removed = vi.spyOn(host, 'removeEventListener')

    unmount()

    expect(removed.mock.calls.some((call) => call[0] === 'scroll')).toBe(true)
  })
})
