import * as React from "react"
import { Slot } from "@radix-ui/react-slot"
import { cva, type VariantProps } from "class-variance-authority"

import { cn } from "@/lib/utils"

const buttonVariants = cva(
  "inline-flex items-center justify-center gap-2 whitespace-nowrap transition-all disabled:pointer-events-none disabled:opacity-50 [&_svg]:pointer-events-none [&_svg:not([class*='size-'])]:size-4 shrink-0 [&_svg]:shrink-0 outline-none focus-visible:border-ring focus-visible:ring-ring/50 focus-visible:ring-[3px]",
  {
    variants: {
      variant: {
        pill: "bg-ink text-on-ink hover:bg-ink/90",
        "pill-outline": "border border-hairline bg-card text-ink hover:bg-pill",
        ghost: "hover:bg-accent hover:text-accent-foreground",
      },
      size: {
        pill: "h-14 rounded-pill px-6 text-card-title font-semibold",
        "pill-sm": "h-10 rounded-pill px-4 text-label-lg",
        sm: "h-8 rounded-pill gap-1.5 px-3 text-label-sm has-[>svg]:px-2.5",
      },
    },
    defaultVariants: {
      variant: "pill",
      size: "pill",
    },
  }
)

function Button({
  className,
  variant,
  size,
  asChild = false,
  ...props
}: React.ComponentProps<"button"> &
  VariantProps<typeof buttonVariants> & {
    asChild?: boolean
  }) {
  const Comp = asChild ? Slot : "button"

  return (
    <Comp
      data-slot="button"
      className={cn(buttonVariants({ variant, size, className }))}
      {...props}
    />
  )
}

export { Button, buttonVariants }