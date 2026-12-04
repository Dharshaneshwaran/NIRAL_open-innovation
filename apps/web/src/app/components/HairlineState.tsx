import type { ComponentType, ReactNode } from 'react'
import type { HairlineProps } from '@lucasmarkes/hairline/react'

/**
 * A small Hairline figure (isometric line art that answers the pointer) over a message, for loading
 * and empty states. Same pattern and palette as the TMM web app (erp/components/EmptyState.tsx).
 */
export function HairlineState({ figure: Figure, label, children }: {
  figure: ComponentType<HairlineProps>
  /** Accessible description of the figure. */
  label: string
  children?: ReactNode
}) {
  return (
    <div className="flex flex-col items-center gap-3 py-10 text-center text-sm text-muted-foreground" role="status">
      <div className="hm-hairline">
        <Figure theme="light" intensity={0.5} label={label} />
      </div>
      {children && <div className="max-w-md">{children}</div>}
    </div>
  )
}
