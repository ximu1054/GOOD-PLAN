import { useCallback, useEffect, useState, type DependencyList } from 'react'

/**
 * 取数 + 首屏 loading + 失败重试，对应各卡片「加载中 / 失败 / 空 / 成功」四态。
 * fetcher 需为稳定引用（模块级函数或 useCallback）；deps 变化时重新取数。
 * 失败标记只在请求成功时清掉：重试期间失败块要继续在屏上，把按钮换成「重试中…」；
 * 若在请求开始时清，重试会闪回骨架、按钮禁用态无处可显。
 */
export function useRemoteData<T>(fetcher: () => Promise<T>, deps: DependencyList = []) {
  const [data, setData] = useState<T | null>(null)
  const [failed, setFailed] = useState(false)
  const [loading, setLoading] = useState(true)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    // deps 变化或重试时旧请求可能迟到，结果不得覆盖新请求
    let stale = false
    setLoading(true)
    fetcher()
      .then((next) => {
        if (!stale) {
          setData(next)
          setFailed(false)
        }
      })
      .catch(() => {
        if (!stale) {
          setFailed(true)
        }
      })
      .finally(() => {
        if (!stale) {
          setLoading(false)
        }
      })
    return () => {
      stale = true
    }
  }, [fetcher, ...deps, attempt])

  const retry = useCallback(() => setAttempt((value) => value + 1), [])

  return { data, failed, loading, retry }
}
