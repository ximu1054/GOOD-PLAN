import { describe, it, expect, vi, afterEach } from 'vitest'
import {
  askAssistant,
  requestPlanDraft,
  requestPlanProposal,
  executePlan,
  ARCHIVE_THEN_CREATE_FAILURE,
} from './assistantApi'

/** 与后端 AssistantFrame 同形的帧文本（推送体本身由后端逐帧写出） */
function frame(type: string, text: string | null, planOffer?: boolean): string {
  return `data:${JSON.stringify({ type, text, planOffer: planOffer ?? null })}\n\n`
}

/** 用假 ReadableStream 喂入若干文本块，不依赖真实后端 */
function responseOf(blocks: string[], ok = true) {
  const encoder = new TextEncoder()
  return {
    ok,
    status: ok ? 200 : 500,
    body: new ReadableStream<Uint8Array>({
      start(controller) {
        blocks.forEach((block) => controller.enqueue(encoder.encode(block)))
        controller.close()
      },
    }),
  }
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('askAssistant', () => {
  it('以 POST 提交 message 与 history', async () => {
    const fetchMock = vi.fn().mockResolvedValue(responseOf([frame('chunk', '好。'), frame('end', null)]))
    vi.stubGlobal('fetch', fetchMock)
    const history = [{ role: 'user', text: '从哪开始' }]

    await askAssistant('半小时', history, vi.fn())

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/home/assistant/reply',
      expect.objectContaining({ method: 'POST' }),
    )
    const init = fetchMock.mock.calls[0][1] as RequestInit
    expect(init.headers).toEqual({ 'Content-Type': 'application/json' })
    expect(JSON.parse(init.body as string)).toEqual({ message: '半小时', history, skipPlanIntent: false })
  })

  it('按序回调每个 chunk 的文本，收到 end 后 resolve', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      frame('chunk', '第一段。'),
      frame('chunk', '第二段。'),
      frame('end', null),
    ])))
    const onChunk = vi.fn()

    await askAssistant('问一句', [], onChunk)

    expect(onChunk.mock.calls.map(([text]) => text)).toEqual(['第一段。', '第二段。'])
  })

  it('同一块字节里的多帧都会被拆出来', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      frame('chunk', '甲。') + frame('chunk', '乙。'),
      frame('end', null),
    ])))
    const onChunk = vi.fn()

    await askAssistant('问一句', [], onChunk)

    expect(onChunk.mock.calls.map(([text]) => text)).toEqual(['甲。', '乙。'])
  })

  it('跨块的半帧缓冲到下一块才解析', async () => {
    const whole = frame('chunk', '第一段。')
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      whole.slice(0, 12),
      whole.slice(12) + frame('end', null),
    ])))
    const onChunk = vi.fn()

    await askAssistant('问一句', [], onChunk)

    expect(onChunk).toHaveBeenCalledTimes(1)
    expect(onChunk).toHaveBeenCalledWith('第一段。')
  })

  it('未知 type 的帧被忽略且不报错', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      frame('ping', '心跳'),
      frame('chunk', '正文。'),
      frame('end', null),
    ])))
    const onChunk = vi.fn()

    await expect(askAssistant('问一句', [], onChunk)).resolves.toEqual({ planOffer: false })

    expect(onChunk.mock.calls.map(([text]) => text)).toEqual(['正文。'])
  })

  it('非 2xx 响应抛「发送失败，请重试」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([frame('chunk', '半句。')], false)))
    await expect(askAssistant('问一句', [], vi.fn())).rejects.toThrow('发送失败，请重试')
  })

  it('网络异常抛「发送失败，请重试」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    await expect(askAssistant('问一句', [], vi.fn())).rejects.toThrow('发送失败，请重试')
  })

  it('流未收到 end 就结束了：已收到的文本仍回调，整体按失败处理', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([frame('chunk', '半句。')])))
    const onChunk = vi.fn()

    await expect(askAssistant('问一句', [], onChunk)).rejects.toThrow('发送失败，请重试')
    expect(onChunk).toHaveBeenCalledWith('半句。')
  })
})

describe('askAssistant planOffer 与 skipPlanIntent（add-plan-intent-offer T3）', () => {
  it('收尾帧 planOffer=true 时 resolve {planOffer:true}', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      frame('chunk', '看起来你想定个计划，要我帮你做一份吗？'),
      frame('end', null, true),
    ])))

    await expect(askAssistant('帮我制定一份计划', [], vi.fn())).resolves.toEqual({ planOffer: true })
  })

  it('收尾帧 planOffer 为 null 时 resolve {planOffer:false}', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      frame('chunk', '好。'),
      frame('end', null),
    ])))

    await expect(askAssistant('嗯嗯', [], vi.fn())).resolves.toEqual({ planOffer: false })
  })

  it('第四参 true 时 body 带 skipPlanIntent=true', async () => {
    const fetchMock = vi.fn().mockResolvedValue(responseOf([frame('chunk', '好。'), frame('end', null)]))
    vi.stubGlobal('fetch', fetchMock)

    await askAssistant('帮我制定一份计划', [], vi.fn(), true)

    const init = fetchMock.mock.calls[0][1] as RequestInit
    expect(JSON.parse(init.body as string)).toEqual({
      message: '帮我制定一份计划',
      history: [],
      skipPlanIntent: true,
    })
  })

  it('缺省第四参 body skipPlanIntent=false', async () => {
    const fetchMock = vi.fn().mockResolvedValue(responseOf([frame('chunk', '好。'), frame('end', null)]))
    vi.stubGlobal('fetch', fetchMock)

    await askAssistant('嗯嗯', [], vi.fn())

    const init = fetchMock.mock.calls[0][1] as RequestInit
    expect(JSON.parse(init.body as string).skipPlanIntent).toBe(false)
  })

  it('chunk 帧带 planOffer=true 被忽略，只认收尾帧（审查 N1）', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      frame('chunk', '正文。', true),
      frame('end', null),
    ])))

    await expect(askAssistant('嗯嗯', [], vi.fn())).resolves.toEqual({ planOffer: false })
  })
})

describe('requestPlanDraft', () => {
  it('以 POST 提交 goalText 到计划草案端点', async () => {
    const fetchMock = vi.fn().mockResolvedValue(responseOf([frame('chunk', '好。'), frame('end', null)]))
    vi.stubGlobal('fetch', fetchMock)

    await requestPlanDraft('我想养成阅读习惯', vi.fn())

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/home/assistant/plan/draft',
      expect.objectContaining({ method: 'POST' }),
    )
    const init = fetchMock.mock.calls[0][1] as RequestInit
    expect(init.headers).toEqual({ 'Content-Type': 'application/json' })
    expect(JSON.parse(init.body as string)).toEqual({ goalText: '我想养成阅读习惯' })
  })

  it('按序回调 chunk 文本，帧契约与 reply 一致', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([
      frame('chunk', '第一段。'),
      frame('chunk', '第二段。'),
      frame('end', null),
    ])))
    const onChunk = vi.fn()

    await requestPlanDraft('目标', onChunk)

    expect(onChunk.mock.calls.map(([text]) => text)).toEqual(['第一段。', '第二段。'])
  })

  it('非 2xx / 网络异常 / 无 end 帧均抛「发送失败，请重试」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([frame('chunk', '半句。')], false)))
    await expect(requestPlanDraft('目标', vi.fn())).rejects.toThrow('发送失败，请重试')

    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    await expect(requestPlanDraft('目标', vi.fn())).rejects.toThrow('发送失败，请重试')

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseOf([frame('chunk', '半句。')])))
    await expect(requestPlanDraft('目标', vi.fn())).rejects.toThrow('发送失败，请重试')
  })
})

describe('requestPlanProposal', () => {
  const proposal = {
    title: '每天读一段书',
    description: '睡前读一段',
    miniAction: '翻开书只读一段',
    anchor: '睡前坐到床上之后',
    willArchive: { id: 1, title: '每天背单词' },
  }

  it('以 POST 提交 goalText 与 planText，返回提案 JSON', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200, json: async () => proposal })
    vi.stubGlobal('fetch', fetchMock)

    await expect(requestPlanProposal('我想养成阅读习惯', '先读一段。')).resolves.toEqual(proposal)

    expect(fetchMock).toHaveBeenCalledWith('/api/home/assistant/plan/proposal', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ goalText: '我想养成阅读习惯', planText: '先读一段。' }),
    })
  })

  it('非 2xx 与网络异常抛「发送失败，请重试」', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 500, json: async () => ({}) }))
    await expect(requestPlanProposal('目标', '计划')).rejects.toThrow('发送失败，请重试')

    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    await expect(requestPlanProposal('目标', '计划')).rejects.toThrow('发送失败，请重试')
  })
})

describe('executePlan（T6：归档+创建编排，复用既有 goals 接口）', () => {
  const payload = {
    title: '每天读一段书',
    description: '睡前读一段',
    miniAction: '翻开书只读一段',
    anchor: '睡前坐到床上之后',
  }
  const goalBody = {
    id: 2,
    title: payload.title,
    description: payload.description,
    miniAction: payload.miniAction,
    anchor: payload.anchor,
    status: 'active',
    createdAt: '2026-12-08T10:00:00',
    archivedAt: null,
  }

  /** 按 URL 分派的 fetch mock：归档 PUT / 创建 POST 各自可控成败 */
  function fetchByRoute(archiveOk: boolean, createOk: boolean) {
    return vi.fn().mockImplementation((url: string) => {
      if (String(url).endsWith('/archive')) {
        return Promise.resolve({ ok: archiveOk, status: archiveOk ? 200 : 500, json: async () => goalBody })
      }
      return Promise.resolve({ ok: createOk, status: createOk ? 201 : 500, json: async () => goalBody })
    })
  }

  it('willArchive 非空：先归档再创建，顺序不可颠倒', async () => {
    const fetchMock = fetchByRoute(true, true)
    vi.stubGlobal('fetch', fetchMock)

    await executePlan(1, payload)

    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/home/goals/1/archive')
    expect((fetchMock.mock.calls[0][1] as RequestInit).method).toBe('PUT')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/home/goals')
    expect(JSON.parse((fetchMock.mock.calls[1][1] as RequestInit).body as string)).toEqual(payload)
  })

  it('willArchive 为空：仅创建，不发归档请求', async () => {
    const fetchMock = fetchByRoute(true, true)
    vi.stubGlobal('fetch', fetchMock)

    await executePlan(null, payload)

    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/home/goals')
  })

  it('归档成功而创建失败：抛半落地提示文案，不静默吞掉', async () => {
    vi.stubGlobal('fetch', fetchByRoute(true, false))

    await expect(executePlan(1, payload)).rejects.toThrow(ARCHIVE_THEN_CREATE_FAILURE)
    expect(ARCHIVE_THEN_CREATE_FAILURE).toBe('已归档旧目标但创建失败，请重试创建')
  })

  it('归档失败：抛归档错误且不触发创建', async () => {
    const fetchMock = fetchByRoute(false, true)
    vi.stubGlobal('fetch', fetchMock)

    await expect(executePlan(1, payload)).rejects.toThrow('归档失败，请重试')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/home/goals/1/archive')
  })

  it('无归档时创建失败：抛创建错误文案', async () => {
    vi.stubGlobal('fetch', fetchByRoute(true, false))

    await expect(executePlan(null, payload)).rejects.toThrow('提交失败，请重试')
  })
})
