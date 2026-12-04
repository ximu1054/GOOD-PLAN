import { renderHook, act, waitFor } from '@testing-library/react'
import { describe, it, expect, vi } from 'vitest'
import { useRemoteData } from './useRemoteData'

describe('useRemoteData', () => {
  it('首屏未返回时 loading 为真且 data 为空', () => {
    const fetcher = () => new Promise<string>(() => {})
    const { result } = renderHook(() => useRemoteData(fetcher))

    expect(result.current.loading).toBe(true)
    expect(result.current.data).toBeNull()
    expect(result.current.failed).toBe(false)
  })

  it('取数成功后 data 有值且不标记失败', async () => {
    const fetcher = vi.fn().mockResolvedValue('ready')
    const { result } = renderHook(() => useRemoteData(fetcher))

    await waitFor(() => expect(result.current.data).toBe('ready'))
    expect(result.current.loading).toBe(false)
    expect(result.current.failed).toBe(false)
  })

  it('取数失败时标记失败并结束加载', async () => {
    const fetcher = vi.fn().mockRejectedValue(new Error('boom'))
    const { result } = renderHook(() => useRemoteData(fetcher))

    await waitFor(() => expect(result.current.failed).toBe(true))
    expect(result.current.loading).toBe(false)
    expect(result.current.data).toBeNull()
  })

  it('retry 期间保持失败标记，让失败块停在「重试中…」', async () => {
    const fetcher = vi
      .fn()
      .mockRejectedValueOnce(new Error('boom'))
      .mockReturnValueOnce(new Promise<string>(() => {}))
    const { result } = renderHook(() => useRemoteData(fetcher))

    await waitFor(() => expect(result.current.failed).toBe(true))
    act(() => {
      result.current.retry()
    })

    await waitFor(() => expect(fetcher).toHaveBeenCalledTimes(2))
    expect(result.current.failed).toBe(true)
    expect(result.current.loading).toBe(true)
  })

  it('重试成功后清掉失败标记', async () => {
    const fetcher = vi
      .fn()
      .mockRejectedValueOnce(new Error('boom'))
      .mockResolvedValueOnce('ready')
    const { result } = renderHook(() => useRemoteData(fetcher))

    await waitFor(() => expect(result.current.failed).toBe(true))
    act(() => {
      result.current.retry()
    })

    await waitFor(() => expect(result.current.data).toBe('ready'))
    expect(result.current.failed).toBe(false)
    expect(result.current.loading).toBe(false)
  })

  it('deps 变化时旧请求的迟到结果不覆盖新结果', async () => {
    let resolveFirst: (value: string) => void = () => {}
    const first = new Promise<string>((resolve) => {
      resolveFirst = resolve
    })
    const fetcher = vi.fn().mockReturnValueOnce(first).mockResolvedValueOnce('new')
    const { result, rerender } = renderHook(
      ({ dep }: { dep: number }) => useRemoteData(fetcher, [dep]),
      { initialProps: { dep: 0 } },
    )

    rerender({ dep: 1 })
    await waitFor(() => expect(result.current.data).toBe('new'))
    await act(async () => {
      resolveFirst('old')
    })

    expect(result.current.data).toBe('new')
  })
})
