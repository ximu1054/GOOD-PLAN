import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { GoalsTab } from './GoalsTab'
import {
  getGoals,
  checkupGoal,
  createGoal,
  archiveGoal,
  type GoalData,
  type GoalsData,
  type GoalPayload,
} from '@/lib/goalsApi'

vi.mock('@/lib/goalsApi', () => ({
  getGoals: vi.fn(),
  checkupGoal: vi.fn(),
  createGoal: vi.fn(),
  archiveGoal: vi.fn(),
}))

const activeGoal: GoalData = {
  id: 1,
  title: '每天背单词',
  description: '用碎片时间背单词',
  miniAction: '背 5 个单词',
  anchor: '吃完早饭',
  status: 'active',
  createdAt: '2026-12-01T08:00:00',
  archivedAt: null,
}

const archivedGoal: GoalData = {
  id: 2,
  title: '每天读 20 页',
  description: null,
  miniAction: null,
  anchor: null,
  status: 'archived',
  createdAt: '2026-11-01T08:00:00',
  archivedAt: '2026-11-03T09:00:00',
}

const emptyList: GoalsData = { activeGoal: null, archivedGoals: [] }

function mockList(list: GoalsData) {
  vi.mocked(getGoals).mockResolvedValue(list)
}

function fillTitle(value: string) {
  fireEvent.change(screen.getByLabelText('目标名'), { target: { value } })
}

describe('GoalsTab', () => {
  beforeEach(() => {
    // resetAllMocks 而非 clearAllMocks：mockResolvedValueOnce 的队列不会被 clear 清空，
    // 上一个用例失败时未消费的 Once 会泄漏到下一个用例。
    vi.resetAllMocks()
    mockList({ activeGoal, archivedGoals: [] })
    vi.mocked(checkupGoal).mockResolvedValue({ warnings: [] })
    vi.mocked(createGoal).mockResolvedValue(activeGoal)
    vi.mocked(archiveGoal).mockResolvedValue({
      ...activeGoal,
      status: 'archived',
      archivedAt: '2026-12-04T10:00:00',
    })
  })

  it('取数中展示骨架', () => {
    vi.mocked(getGoals).mockReturnValue(new Promise<GoalsData>(() => {}))
    render(<GoalsTab />)
    expect(screen.getByTestId('block-skeleton')).toBeInTheDocument()
  })

  it('展示当前目标卡片与单目标提示', async () => {
    render(<GoalsTab />)

    expect(await screen.findByText('当前目标')).toBeInTheDocument()
    expect(screen.getByText('每天背单词')).toBeInTheDocument()
    expect(screen.getByText('用碎片时间背单词')).toBeInTheDocument()
    expect(screen.getByText('最小动作：背 5 个单词')).toBeInTheDocument()
    expect(screen.getByText('锚点：吃完早饭')).toBeInTheDocument()
    expect(screen.getByText('自 12月1日 起')).toBeInTheDocument()
    expect(screen.getByText('同时只追 1 个目标，归档后可创建')).toBeInTheDocument()
    expect(screen.queryByText('创建一个目标')).not.toBeInTheDocument()
  })

  it('当前目标卡展示进行中徽章', async () => {
    render(<GoalsTab />)

    await screen.findByText('当前目标')
    const badge = screen.getByText('进行中')
    expect(badge.className).toMatch(/bg-success-tint/)
    expect(badge.className).toMatch(/text-success-ink/)
  })

  it('描述、最小动作、锚点为空时不渲染对应行', async () => {
    mockList({
      activeGoal: { ...activeGoal, description: null, miniAction: null, anchor: null },
      archivedGoals: [],
    })
    render(<GoalsTab />)

    await screen.findByText('每天背单词')
    expect(screen.queryByText(/^最小动作：/)).not.toBeInTheDocument()
    expect(screen.queryByText(/^锚点：/)).not.toBeInTheDocument()
  })

  it('无进行中目标时展示创建表单', async () => {
    mockList(emptyList)
    render(<GoalsTab />)

    expect(await screen.findByText('创建一个目标')).toBeInTheDocument()
    expect(screen.getByLabelText('目标名')).toBeInTheDocument()
    expect(screen.getByLabelText('描述')).toBeInTheDocument()
    expect(screen.getByLabelText('最小动作')).toBeInTheDocument()
    expect(screen.getByLabelText('锚点')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '创建目标' })).toBeInTheDocument()
    expect(screen.queryByText('同时只追 1 个目标，归档后可创建')).not.toBeInTheDocument()
  })

  it('创建表单可取消：收起表单并清空输入', async () => {
    mockList(emptyList)
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('还没想好')
    fireEvent.click(screen.getByRole('button', { name: '取消' }))

    expect(screen.queryByLabelText('目标名')).not.toBeInTheDocument()
    // 收起态与提交按钮同为「创建目标」，靠表单是否还在区分两者
    expect(screen.getByTestId('goal-form-collapsed')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))
    expect(screen.getByLabelText('目标名')).toHaveValue('')
  })

  it('归档先展示确认，取消不调用归档接口', async () => {
    render(<GoalsTab />)

    fireEvent.click(await screen.findByRole('button', { name: '归档目标' }))
    expect(screen.getByText('归档后历史打卡保留。确认归档？')).toBeInTheDocument()
    expect(archiveGoal).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: '取消' }))
    expect(screen.queryByText('归档后历史打卡保留。确认归档？')).not.toBeInTheDocument()
    expect(screen.getByText('每天背单词')).toBeInTheDocument()
  })

  it('确认归档后重新取数并展示表单与已归档列表', async () => {
    vi.mocked(getGoals)
      .mockResolvedValueOnce({ activeGoal, archivedGoals: [] })
      .mockResolvedValueOnce({ activeGoal: null, archivedGoals: [archivedGoal] })
    render(<GoalsTab />)

    fireEvent.click(await screen.findByRole('button', { name: '归档目标' }))
    fireEvent.click(screen.getByRole('button', { name: '确认归档' }))

    await waitFor(() => expect(archiveGoal).toHaveBeenCalledWith(1))
    expect(await screen.findByText('创建一个目标')).toBeInTheDocument()
    expect(screen.getByText('已归档')).toBeInTheDocument()
  })

  it('按接口顺序展示已归档列表与 M月D日 归档日期', async () => {
    mockList({
      activeGoal: null,
      archivedGoals: [
        { ...archivedGoal, id: 3, title: '每天读 20 页' },
        { ...archivedGoal, id: 4, title: '每天走 10 分钟', archivedAt: '2026-11-02T09:00:00' },
      ],
    })
    render(<GoalsTab />)

    await screen.findByText('已归档')
    const items = screen.getAllByRole('listitem')
    expect(items).toHaveLength(2)
    expect(items[0]).toHaveTextContent('每天读 20 页')
    expect(items[0]).toHaveTextContent('已归档 · 11月3日')
    expect(items[1]).toHaveTextContent('每天走 10 分钟')
    expect(items[1]).toHaveTextContent('已归档 · 11月2日')
  })

  it('已归档为空时不渲染已归档区块', async () => {
    render(<GoalsTab />)
    await screen.findByText('当前目标')
    expect(screen.queryByText('已归档')).not.toBeInTheDocument()
  })

  it('体检有预警时不创建并展示两个动作', async () => {
    mockList(emptyList)
    vi.mocked(checkupGoal).mockResolvedValue({
      warnings: [
        {
          code: 'volume_too_large',
          message: '目标量偏大（100个），更难持续',
          suggestion: '建议先降到约 20个（原目标的 1/5），或只保留 15 秒能干完的版本',
        },
      ],
    })
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('每天背 100 个单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))

    expect(await screen.findByText('目标量偏大（100个），更难持续')).toBeInTheDocument()
    expect(screen.getByText('建议先降到约 20个（原目标的 1/5），或只保留 15 秒能干完的版本')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '仍然创建' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '按建议调整' })).toBeInTheDocument()
    expect(createGoal).not.toHaveBeenCalled()
  })

  it('体检预警用 warn 色，输入框用新圆角语言', async () => {
    mockList(emptyList)
    vi.mocked(checkupGoal).mockResolvedValue({
      warnings: [{ code: 'volume_too_large', message: '目标量偏大（100个），更难持续', suggestion: '建议降低' }],
    })
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    expect(screen.getByLabelText('目标名').className).toMatch(/rounded-input/)
    fillTitle('每天背 100 个单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))

    const message = await screen.findByText('目标量偏大（100个），更难持续')
    const warningBox = message.closest('[data-testid="checkup-warnings"]')
    expect(warningBox?.className).toMatch(/bg-warn-tint/)
    expect(warningBox?.className).toMatch(/border-warn-ink\//)
  })

  it('仍然创建调用创建接口并刷新', async () => {
    vi.mocked(getGoals)
      .mockResolvedValueOnce(emptyList)
      .mockResolvedValueOnce({ activeGoal, archivedGoals: [] })
    vi.mocked(checkupGoal).mockResolvedValue({
      warnings: [{ code: 'volume_too_large', message: '目标量偏大（100个），更难持续', suggestion: '建议降低' }],
    })
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('每天背 100 个单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))
    fireEvent.click(await screen.findByRole('button', { name: '仍然创建' }))

    await waitFor(() => expect(createGoal).toHaveBeenCalledTimes(1))
    const payload = vi.mocked(createGoal).mock.calls[0][0] as GoalPayload
    expect(payload.title).toBe('每天背 100 个单词')
    expect(payload.description).toBe('')
    expect(payload.miniAction).toBe('')
    expect(payload.anchor).toBe('')
    expect(await screen.findByText('当前目标')).toBeInTheDocument()
  })

  it('体检请求失败时提供跳过体检直接创建，点击即可创建成功', async () => {
    vi.mocked(getGoals)
      .mockResolvedValueOnce(emptyList)
      .mockResolvedValueOnce({ activeGoal, archivedGoals: [] })
    vi.mocked(checkupGoal).mockRejectedValue(new Error('提交失败，请重试'))
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('每天背单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))

    expect(
      await screen.findByText('体检暂时不可用，可以跳过体检直接创建'),
    ).toBeInTheDocument()
    expect(createGoal).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: '跳过体检直接创建' }))

    await waitFor(() => expect(createGoal).toHaveBeenCalledTimes(1))
    expect(await screen.findByText('当前目标')).toBeInTheDocument()
  })

  it('按建议调整清空预警且不创建', async () => {
    mockList(emptyList)
    vi.mocked(checkupGoal).mockResolvedValue({
      warnings: [{ code: 'volume_too_large', message: '目标量偏大（100个），更难持续', suggestion: '建议降低' }],
    })
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('每天背 100 个单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))
    fireEvent.click(await screen.findByRole('button', { name: '按建议调整' }))

    expect(screen.queryByText('目标量偏大（100个），更难持续')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '创建目标' })).toBeInTheDocument()
    expect(createGoal).not.toHaveBeenCalled()
  })

  it('编辑任一字段清空预警并恢复创建目标', async () => {
    mockList(emptyList)
    vi.mocked(checkupGoal).mockResolvedValue({
      warnings: [{ code: 'volume_too_large', message: '目标量偏大（100个），更难持续', suggestion: '建议降低' }],
    })
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('每天背 100 个单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))
    await screen.findByText('目标量偏大（100个），更难持续')

    fillTitle('每天背 20 个单词')

    expect(screen.queryByText('目标量偏大（100个），更难持续')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '创建目标' })).toBeInTheDocument()
    expect(createGoal).not.toHaveBeenCalled()
  })

  it('目标名为空白时不发起体检或创建', async () => {
    mockList(emptyList)
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))

    expect(screen.getByText('请填写目标名')).toBeInTheDocument()
    expect(checkupGoal).not.toHaveBeenCalled()
    expect(createGoal).not.toHaveBeenCalled()
  })

  it('清单加载失败展示失败文案', async () => {
    vi.mocked(getGoals).mockRejectedValue(new Error('network'))
    render(<GoalsTab />)
    expect(await screen.findByText('加载失败，请稍后重试')).toBeInTheDocument()
  })

  it('创建失败展示提交失败并保留表单内容', async () => {
    mockList(emptyList)
    vi.mocked(createGoal).mockRejectedValue(new Error('提交失败，请重试'))
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('每天背单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))

    expect(await screen.findByText('提交失败，请重试')).toBeInTheDocument()
    expect(screen.getByLabelText('目标名')).toHaveValue('每天背单词')
    expect(screen.getByText('创建一个目标')).toBeInTheDocument()
  })

  it('创建 409 展示专属文案并保留表单内容', async () => {
    mockList(emptyList)
    vi.mocked(createGoal).mockRejectedValue(new Error('已有进行中目标，请先归档'))
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    fillTitle('每天背单词')
    fireEvent.click(screen.getByRole('button', { name: '创建目标' }))

    expect(await screen.findByText('已有进行中目标，请先归档')).toBeInTheDocument()
    expect(screen.getByLabelText('目标名')).toHaveValue('每天背单词')
  })

  it('归档失败展示失败文案且当前卡片保持', async () => {
    vi.mocked(archiveGoal).mockRejectedValue(new Error('归档失败，请重试'))
    render(<GoalsTab />)

    fireEvent.click(await screen.findByRole('button', { name: '归档目标' }))
    fireEvent.click(screen.getByRole('button', { name: '确认归档' }))

    expect(await screen.findByText('归档失败，请重试')).toBeInTheDocument()
    expect(screen.getByText('每天背单词')).toBeInTheDocument()
    expect(getGoals).toHaveBeenCalledTimes(1)
  })

  it('清单加载失败时提供重试，点击后重新取数', async () => {
    vi.mocked(getGoals).mockRejectedValueOnce(new Error('network'))
    render(<GoalsTab />)

    fireEvent.click(await screen.findByRole('button', { name: '重试' }))

    expect(await screen.findByText('当前目标')).toBeInTheDocument()
    expect(getGoals).toHaveBeenCalledTimes(2)
  })

  it('归档 409 展示目标已归档或不存在', async () => {
    vi.mocked(archiveGoal).mockRejectedValue(new Error('目标已归档或不存在，刷新后再试'))
    render(<GoalsTab />)

    fireEvent.click(await screen.findByRole('button', { name: '归档目标' }))
    fireEvent.click(screen.getByRole('button', { name: '确认归档' }))

    expect(await screen.findByText('目标已归档或不存在，刷新后再试')).toBeInTheDocument()
  })

  it('三个文本字段限制 255 字，描述不限', async () => {
    mockList(emptyList)
    render(<GoalsTab />)

    await screen.findByText('创建一个目标')
    expect(screen.getByLabelText('目标名')).toHaveAttribute('maxLength', '255')
    expect(screen.getByLabelText('最小动作')).toHaveAttribute('maxLength', '255')
    expect(screen.getByLabelText('锚点')).toHaveAttribute('maxLength', '255')
    expect(screen.getByLabelText('描述')).not.toHaveAttribute('maxLength')
  })

  it('页面不出现连续天数文案', async () => {
    render(<GoalsTab />)
    await screen.findByText('当前目标')
    expect(screen.queryByText(/连续|streak/i)).not.toBeInTheDocument()
  })
})
