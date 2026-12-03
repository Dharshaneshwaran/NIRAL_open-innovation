import { useQuery } from '@tanstack/react-query'
import { Loader2 } from 'lucide-react'
import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '@/api/client'
import { ErrorNotice } from '../components/common'
import { useSession } from '../session'

type MapCluster = { id: string; label: string; keywords: string[]; size: number; center: [number, number] }
type MapPoint = { id: string; x: number; y: number; cluster_id: string | null; type: string; title: string | null; saved_by: string }
type MapData = {
  map_run: { id: string; finished_at: string; item_count: number } | null
  clusters: MapCluster[]
  points: MapPoint[]
  pending_count: number
}

const COLORS = ['#2563eb', '#16a34a', '#db2777', '#ea580c', '#7c3aed', '#0891b2', '#ca8a04', '#dc2626']
const NOISE = '#a1a1aa'
const SIZE = 1000
const PAD = 80
/** Map coordinates are in [-1, 1] (worker scales them); convert to SVG units. */
const px = (v: number) => PAD + ((v + 1) / 2) * (SIZE - 2 * PAD)

/** Team map (docs/architecture/10-visualizer.md): similar items sit close together. */
export function MapPage() {
  const { team } = useSession()
  const navigate = useNavigate()
  const [hover, setHover] = useState<MapPoint | null>(null)
  const map = useQuery({ queryKey: ['map', team.id], queryFn: () => api<MapData>('/v1/map') })

  const color = useMemo(() => {
    const m = new Map<string, string>()
    map.data?.clusters.forEach((c, i) => m.set(c.id, COLORS[i % COLORS.length]))
    return m
  }, [map.data])

  if (map.isPending) return <Loader2 className="m-8 size-6 animate-spin text-nav-icon" aria-label="Loading" />
  if (map.error) return <ErrorNotice error={map.error} />
  const d = map.data
  if (!d.map_run || d.points.length === 0) {
    return (
      <div className="p-6 text-sm text-muted-foreground">
        No map yet. The map is built once the team has 5 ready items; it can take a minute after that.
      </div>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h1 className="text-xl font-semibold">Map</h1>
        <p className="text-xs text-muted-foreground">
          {d.points.length} items · {d.clusters.length} groups · updated {new Date(d.map_run.finished_at).toLocaleString()}
          {d.pending_count > 0 && ` · ${d.pending_count} new items not placed yet`}
        </p>
      </div>

      <div className="relative overflow-hidden rounded-2xl border bg-card">
        <svg viewBox={`0 0 ${SIZE} ${SIZE * 0.7}`} className="h-auto w-full" role="img" aria-label="Map of saved items">
          <g>
            {d.points.map(p => (
              <circle
                key={p.id}
                cx={px(p.x)}
                cy={px(p.y) * 0.7}
                r={hover?.id === p.id ? 13 : 9}
                fill={p.cluster_id ? color.get(p.cluster_id) : NOISE}
                fillOpacity={0.85}
                stroke="white"
                strokeWidth={2}
                className="cursor-pointer transition-all"
                onMouseEnter={() => setHover(p)}
                onMouseLeave={() => setHover(null)}
                onClick={() => navigate(`/items/${p.id}`)}
              >
                <title>{p.title ?? p.type}</title>
              </circle>
            ))}
          </g>
          {d.clusters.map(c => (
            <text
              key={c.id}
              x={px(c.center[0])}
              y={px(c.center[1]) * 0.7 - 22}
              textAnchor="middle"
              className="pointer-events-none fill-foreground text-[22px] font-semibold"
              style={{ paintOrder: 'stroke', stroke: 'white', strokeWidth: 6 }}
            >
              {c.label}
            </text>
          ))}
        </svg>
        {hover && (
          <div className="pointer-events-none absolute left-3 top-3 max-w-xs rounded-lg border bg-background/95 px-3 py-2 text-xs shadow">
            <p className="font-medium">{hover.title ?? '(untitled)'}</p>
            <p className="text-muted-foreground">{hover.type} · saved by {hover.saved_by}</p>
          </div>
        )}
      </div>

      <ul className="flex flex-wrap gap-2 text-xs">
        {d.clusters.map(c => (
          <li key={c.id} className="flex items-center gap-1.5 rounded-full border px-2.5 py-1">
            <span className="size-2.5 rounded-full" style={{ background: color.get(c.id) }} />
            {c.label} <span className="text-muted-foreground">({c.size})</span>
          </li>
        ))}
        {d.points.some(p => !p.cluster_id) && (
          <li className="flex items-center gap-1.5 rounded-full border px-2.5 py-1">
            <span className="size-2.5 rounded-full" style={{ background: NOISE }} /> ungrouped
          </li>
        )}
      </ul>
    </div>
  )
}
