import { clsx, type ClassValue } from "clsx"
import { extendTailwindMerge } from "tailwind-merge"

// visual-theme 的自定义字号语义类不在 tailwind-merge 默认白名单里，
// 不登记会被当成文字颜色、被 text-muted 之类的颜色类覆盖掉。
const twMerge = extendTailwindMerge({
  extend: {
    classGroups: {
      "font-size": [
        { text: ["hero", "metric", "card-title", "body-md", "label-lg", "label-sm", "mono-sm"] },
      ],
    },
  },
})

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}
