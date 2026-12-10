import { render } from '@testing-library/react'
import type { ReactElement } from 'react'

/**
 * 把面板渲染进壳的真实滚动容器（`main`）里，返回 RTL 结果与容器本身。
 * 滚动类用例都需要一个能读写的 `main`（组件经 `closest('main')` 找它）；
 * 这段样板在多个测试文件里重复了多次（DRY 第三次提炼）。
 */
export function renderInMain(ui: ReactElement) {
  const view = render(<main>{ui}</main>)
  const host = view.container.querySelector('main') as HTMLElement
  return { ...view, host }
}

/**
 * 给容器装上可预测的滚动几何：`scrollTop` 的写入会被钳到 `scrollHeight - clientHeight`，
 * 与真实浏览器一致（jsdom 默认不钳制，会让滚动类断言只反映实现写法而非行为）。
 * 返回读回当前滚动位置的 getter 与改高内容的方法，供"内容继续变高"这类场景使用。
 */
export function withScrollGeometry(host: HTMLElement, initialScrollHeight: number, clientHeight = 600) {
  let top = 0
  let scrollHeight = initialScrollHeight
  Object.defineProperty(host, 'scrollHeight', { get: () => scrollHeight, configurable: true })
  Object.defineProperty(host, 'clientHeight', { value: clientHeight, configurable: true })
  Object.defineProperty(host, 'scrollTop', {
    get: () => top,
    set: (value: number) => {
      top = Math.min(value, scrollHeight - clientHeight)
    },
    configurable: true,
  })
  return {
    /** 当前滚动位置（已按浏览器语义钳制） */
    scrollTop: () => top,
    /** 已滚到底时的位置 */
    maxScroll: () => scrollHeight - clientHeight,
    /** 内容长高（模拟又上一行字） */
    grow: (by: number) => {
      scrollHeight += by
    },
    /** 直接设定滚动位置（模拟用户手动滚动） */
    setScrollTop: (value: number) => {
      top = value
    },
  }
}
