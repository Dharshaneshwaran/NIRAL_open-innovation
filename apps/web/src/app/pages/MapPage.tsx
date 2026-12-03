import { useQuery } from '@tanstack/react-query'
import { Loader2, Maximize2, Minus, Plus, Search, X } from 'lucide-react'
import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '@/api/client'
import { useSearch } from '@/api/hooks'
import type { ItemSummary, ItemType } from '@/api/types'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { TYPE_LABEL } from '@/lib/format'
import { cn } from '@/lib/utils'
import { ErrorNotice, TypeIcon } from '../components/common'
import { ItemCard } from '../components/ItemCard'
import { useSession } from '../session'

type MapCluster = { id: string; label: string; keywords: string[]; size: number; center: [number, number] }
type MapPoint = {
  id: string; x: number; y: number; cluster_id: string | null; type: ItemType
  title: string | null; thumbnail_url: string | null; saved_by: string
}
type MapData = {
  map_run: { id: string; finished_at: string; item_count: number } | null
  clusters: MapCluster[]
  points: MapPoint[]
  pending_count: number
}
type ColorBy = 'group' | 'type'
type View = { k: number; tx: number; ty: number }

// Tableau 10: distinct, calm, colour-blind friendlier than random hues (also used by Embedding Atlas).
const PALETTE = ['#4e79a7', '#f28e2b', '#59a14f', '#e15759', '#b07aa1', '#76b7b2', '#edc948', '#ff9da7', '#9c755f', '#bab0ac']
const NONE = '#a8a29e'
const R = 4.5 // point radius, CSS px
const PAGE = 12

/** Team map in the style of Apple's Embedding Atlas: density, labels on groups, linked list. */
export function MapPage() {
  const { team } = useSession()
  const navigate = useNavigate()
  const map = useQuery({ queryKey: ['map', team.id], queryFn: () => api<MapData>('/v1/map'), refetchInterval: 30_000 })
  // shortcut: first 100 items only (API page limit); points beyond that show without a card. Page through when teams grow.
  const items = useQuery({
    queryKey: ['map-items', team.id],
    queryFn: () => api<{ items: ItemSummary[] }>('/v1/items?limit=100&status=ready').then(r => r.items),
  })

  const [colorBy, setColorBy] = useState<ColorBy>('group')
  const [focus, setFocus] = useState<Set<string>>(new Set()) // legend / bar filters (category keys)
  const [typeFilter, setTypeFilter] = useState<ItemType | null>(null)
  const [selected, setSelected] = useState<string | null>(null)
  const [hover, setHover] = useState<{ p: MapPoint; x: number; y: number } | null>(null)
  const [draft, setDraft] = useState('')
  const [query, setQuery] = useState('')
  const [shown, setShown] = useState(PAGE)
  const search = useSearch(team.id, query, 'all', [])

  const d = map.data
  const points = d?.points ?? []
  const clusters = d?.clusters ?? []
  const clusterById = useMemo(() => new Map(clusters.map(c => [c.id, c])), [clusters])
  const groupColor = useMemo(() => new Map(clusters.map((c, i) => [c.id, PALETTE[i % PALETTE.length]])), [clusters])
  const types = useMemo(() => {
    const n = new Map<ItemType, number>()
    points.forEach(p => n.set(p.type, (n.get(p.type) ?? 0) + 1))
    return [...n.entries()].sort((a, b) => b[1] - a[1])
  }, [points])
  const typeColor = useMemo(() => new Map(types.map(([t], i) => [t, PALETTE[i % PALETTE.length]])), [types])
  const keyOf = useCallback((p: MapPoint) => (colorBy === 'group' ? p.cluster_id ?? 'none' : p.type), [colorBy])
  const colorOf = useCallback(
    (p: MapPoint) => (colorBy === 'group' ? (p.cluster_id ? groupColor.get(p.cluster_id) : undefined) : typeColor.get(p.type)) ?? NONE,
    [colorBy, groupColor, typeColor],
  )

  // Which points are "in": search results, legend focus and the type bar all narrow the set.
  // While a search runs, show everything rather than the previous query's results. Search returns up
  // to 20 ranked items; the map keeps the strong ones (>= 30 % of the best score) so it stays selective.
  const hits = useMemo(() => {
    if (!query || !search.data || search.isFetching) return null
    const best = search.data[0]?.score ?? 0
    return search.data.filter(r => r.score >= best * 0.3).map(r => r.item.id)
  }, [query, search.data, search.isFetching])
  const active = useMemo(() => {
    const hitSet = hits ? new Set(hits) : null
    return new Set(
      points
        .filter(p => (!hitSet || hitSet.has(p.id)) && (!focus.size || focus.has(keyOf(p))) && (!typeFilter || p.type === typeFilter))
        .map(p => p.id),
    )
  }, [points, hits, focus, keyOf, typeFilter])
  const filtered = active.size !== points.length

  const legend = useMemo(() => {
    if (colorBy === 'type') return types.map(([t, n]) => ({ key: t as string, label: TYPE_LABEL[t], n, color: typeColor.get(t)! }))
    const rows = clusters.map(c => ({ key: c.id, label: c.label, n: points.filter(p => p.cluster_id === c.id).length, color: groupColor.get(c.id)! }))
    const loose = points.filter(p => !p.cluster_id).length
    return loose ? [...rows, { key: 'none', label: 'Ungrouped', n: loose, color: NONE }] : rows
  }, [colorBy, types, typeColor, clusters, points, groupColor])

  // Cards under the map: search order when searching, else the selected item's group first.
  const byId = useMemo(() => new Map((items.data ?? []).map(i => [i.id, i])), [items.data])
  const listed = useMemo(() => {
    const sel = points.find(p => p.id === selected)
    let ids = hits ? hits.filter(id => active.has(id)) : points.filter(p => active.has(p.id)).map(p => p.id)
    if (sel && !hits) {
      const same = points.filter(p => active.has(p.id) && p.cluster_id === sel.cluster_id).map(p => p.id)
      ids = [sel.id, ...same.filter(id => id !== sel.id), ...ids.filter(id => !same.includes(id))]
    }
    return ids.map(id => byId.get(id)).filter((i): i is ItemSummary => !!i)
  }, [points, selected, hits, active, byId])
  useEffect(() => setShown(PAGE), [query, focus, typeFilter, colorBy])

  const toggleFocus = (key: string) =>
    setFocus(f => {
      const n = new Set(f)
      if (n.has(key)) n.delete(key)
      else n.add(key)
      return n
    })
  const submit = (e: FormEvent) => {
    e.preventDefault()
    setQuery(draft.trim())
  }
  const clearAll = () => {
    setFocus(new Set())
    setTypeFilter(null)
    setQuery('')
    setDraft('')
    setSelected(null)
  }

  if (map.isPending) return <Loader2 className="m-8 size-6 animate-spin text-nav-icon" aria-label="Loading" />
  if (map.error) return <ErrorNotice error={map.error} />
  if (!d?.map_run || points.length === 0) {
    return (
      <div className="rounded-2xl border bg-card p-8 text-sm text-muted-foreground">
        No map yet. The map is built once the team has 5 ready items; it can take a minute after that.
      </div>
    )
  }

  return (
    <div className="grid gap-4 xl:grid-cols-[minmax(0,1fr)_300px]">
      <div className="flex min-w-0 flex-col gap-4">
        <section className="relative overflow-hidden rounded-2xl border bg-card">
          <div className="flex flex-wrap items-center gap-2 border-b px-3 py-2">
            <label className="flex items-center gap-2 text-xs text-muted-foreground">
              Color
              <select
                value={colorBy}
                onChange={e => { setColorBy(e.target.value as ColorBy); setFocus(new Set()) }}
                className="h-8 rounded-lg border bg-background px-2 text-sm text-foreground"
              >
                <option value="group">Group</option>
                <option value="type">Type</option>
              </select>
            </label>
            <form onSubmit={submit} className="flex min-w-[220px] flex-1 items-center gap-1.5" role="search">
              <div className="relative flex-1">
                <Search className="pointer-events-none absolute left-2.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
                <Input
                  value={draft}
                  onChange={e => setDraft(e.target.value)}
                  placeholder="Find on the map, e.g. tailwind dark mode"
                  aria-label="Find on the map"
                  className="h-8 pl-8"
                />
              </div>
              {search.isFetching && <Loader2 className="size-4 animate-spin text-muted-foreground" aria-label="Searching" />}
            </form>
            <span className="ml-auto text-xs tabular-nums text-muted-foreground">
              {active.size} / {points.length} items
            </span>
            {(filtered || selected) && (
              <Button variant="ghost" size="sm" onClick={clearAll} className="h-8 gap-1 px-2 text-xs">
                <X className="size-3.5" /> Clear
              </Button>
            )}
          </div>
          <MapCanvas
            points={points}
            clusters={clusters}
            active={active}
            filtered={filtered}
            selected={selected}
            colorOf={colorOf}
            onHover={setHover}
            onSelect={setSelected}
            onOpen={id => navigate(`/items/${id}`)}
          />
          <Legend rows={legend} focus={focus} onToggle={toggleFocus} />
          {hover && <HoverCard hover={hover} group={hover.p.cluster_id ? clusterById.get(hover.p.cluster_id)?.label : undefined} />}
          <p className="pointer-events-none absolute bottom-2 left-3 text-[11px] text-muted-foreground">
            Drag to move · scroll to zoom · click to select · double-click to open · R resets
            {d.pending_count > 0 && ` · ${d.pending_count} new items not placed yet`}
          </p>
        </section>

        <section aria-label="Items on the map">
          <div className="mb-2 flex items-baseline justify-between">
            <h2 className="text-sm font-semibold">
              {query && search.isFetching ? `Searching for “${query}”…` : query ? `Matches for “${query}”` : selected ? 'Selected and its group' : filtered ? 'Filtered items' : 'All items'}
            </h2>
            <span className="text-xs text-muted-foreground">{listed.length} items</span>
          </div>
          {items.error && <ErrorNotice error={items.error} />}
          <div className="grid gap-3 sm:grid-cols-2 2xl:grid-cols-3">
            {listed.slice(0, shown).map(i => (
              <div key={i.id} className={cn('rounded-xl', i.id === selected && 'ring-2 ring-ring ring-offset-2 ring-offset-background')}>
                <ItemCard item={i} />
              </div>
            ))}
          </div>
          {listed.length > shown && (
            <div className="mt-3 flex justify-center">
              <Button variant="outline" size="sm" onClick={() => setShown(s => s + PAGE)}>Show more</Button>
            </div>
          )}
        </section>
      </div>

      <aside className="flex flex-col gap-4">
        <Bars
          title="Type"
          rows={types.map(([t, n]) => ({ key: t, label: TYPE_LABEL[t], n, icon: t }))}
          total={points.length}
          active={typeFilter}
          onPick={k => setTypeFilter(f => (f === k ? null : (k as ItemType)))}
        />
        <section className="rounded-2xl border bg-card p-4">
          <h2 className="mb-3 text-sm font-semibold">Groups</h2>
          <ul className="space-y-3">
            {clusters.map(c => (
              <li key={c.id}>
                <button
                  type="button"
                  onClick={() => { setColorBy('group'); toggleFocus(c.id) }}
                  className={cn('w-full cursor-pointer rounded-lg p-2 text-left transition-colors hover:bg-muted', focus.has(c.id) && 'bg-muted')}
                >
                  <span className="flex items-center gap-2 text-sm font-medium">
                    <span className="size-2.5 shrink-0 rounded-full" style={{ background: groupColor.get(c.id) }} />
                    <span className="truncate">{c.label}</span>
                    <span className="ml-auto text-xs tabular-nums text-muted-foreground">{points.filter(p => p.cluster_id === c.id).length}</span>
                  </span>
                  <span className="mt-1 block truncate pl-[18px] text-xs text-muted-foreground">{c.keywords.join(' · ')}</span>
                </button>
              </li>
            ))}
          </ul>
          <p className="mt-3 text-[11px] text-muted-foreground">
            Map updated {new Date(d.map_run.finished_at).toLocaleString()}. Group names come from the words that set each group apart.
          </p>
        </section>
      </aside>
    </div>
  )
}

function Legend({ rows, focus, onToggle }: {
  rows: { key: string; label: string; n: number; color: string }[]; focus: Set<string>; onToggle: (k: string) => void
}) {
  return (
    <ul className="absolute right-3 top-14 max-h-[55%] w-56 overflow-y-auto rounded-xl border bg-background/90 p-1.5 text-xs shadow-sm backdrop-blur" aria-label="Legend">
      {rows.map(r => (
        <li key={r.key}>
          <button
            type="button"
            onClick={() => onToggle(r.key)}
            aria-pressed={focus.has(r.key)}
            className={cn(
              'flex w-full cursor-pointer items-center gap-2 rounded-lg px-2 py-1 text-left hover:bg-muted',
              focus.size > 0 && !focus.has(r.key) && 'opacity-45',
            )}
          >
            <span className="size-2.5 shrink-0 rounded-full" style={{ background: r.color }} />
            <span className="truncate">{r.label}</span>
            <span className="ml-auto tabular-nums text-muted-foreground">{r.n}</span>
          </button>
        </li>
      ))}
    </ul>
  )
}

function Bars({ title, rows, total, active, onPick }: {
  title: string; rows: { key: string; label: string; n: number; icon: ItemType }[]; total: number
  active: string | null; onPick: (k: string) => void
}) {
  const max = Math.max(1, ...rows.map(r => r.n))
  return (
    <section className="rounded-2xl border bg-card p-4">
      <h2 className="mb-3 text-sm font-semibold">{title}</h2>
      <ul className="space-y-1">
        {rows.map(r => (
          <li key={r.key}>
            <button
              type="button"
              onClick={() => onPick(r.key)}
              aria-pressed={active === r.key}
              className={cn('grid w-full cursor-pointer grid-cols-[96px_1fr_28px] items-center gap-2 rounded-lg px-1.5 py-1 text-left text-xs hover:bg-muted',
                active && active !== r.key && 'opacity-45')}
            >
              <span className="flex items-center gap-1.5 truncate"><TypeIcon type={r.icon} className="size-3.5" />{r.label}</span>
              <span className="h-2.5 rounded-full bg-muted">
                <span className="block h-full rounded-full bg-[#4e79a7]" style={{ width: `${(r.n / max) * 100}%` }} />
              </span>
              <span className="text-right tabular-nums text-muted-foreground">{r.n}</span>
            </button>
          </li>
        ))}
      </ul>
      <p className="mt-2 text-[11px] text-muted-foreground">{total} items on the map</p>
    </section>
  )
}

function HoverCard({ hover, group }: { hover: { p: MapPoint; x: number; y: number }; group?: string }) {
  const { p, x, y } = hover
  return (
    <div
      className="pointer-events-none absolute z-10 w-64 rounded-xl border bg-background p-3 text-xs shadow-lg"
      style={{ left: Math.max(8, x + 14), top: Math.max(56, y + 14) }}
    >
      {p.thumbnail_url && <img src={p.thumbnail_url} alt="" className="mb-2 aspect-video w-full rounded-md border object-cover" />}
      <p className="flex items-center gap-1.5 text-muted-foreground"><TypeIcon type={p.type} className="size-3.5" />{TYPE_LABEL[p.type]}</p>
      <p className="mt-1 line-clamp-3 text-sm font-medium text-foreground">{p.title ?? '(untitled)'}</p>
      {group && <p className="mt-1 truncate text-muted-foreground">Group: {group}</p>}
    </div>
  )
}

type Box = { x: number; y: number; w: number; h: number }
const overlaps = (a: Box, list: Box[]) => list.some(b => a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y)

function MapCanvas({ points, clusters, active, filtered, selected, colorOf, onHover, onSelect, onOpen }: {
  points: MapPoint[]; clusters: MapCluster[]; active: Set<string>; filtered: boolean; selected: string | null
  colorOf: (p: MapPoint) => string
  onHover: (h: { p: MapPoint; x: number; y: number } | null) => void
  onSelect: (id: string | null) => void
  onOpen: (id: string) => void
}) {
  const wrap = useRef<HTMLDivElement>(null)
  const canvas = useRef<HTMLCanvasElement>(null)
  const [size, setSize] = useState({ w: 800, h: 520 })
  const [view, setView] = useState<View>({ k: 1, tx: 0, ty: 0 })
  const [hoverId, setHoverId] = useState<string | null>(null)
  const drag = useRef<{ x: number; y: number; moved: boolean } | null>(null)

  useEffect(() => {
    const el = wrap.current
    if (!el) return
    const ro = new ResizeObserver(([e]) => setSize({ w: e.contentRect.width, h: e.contentRect.height }))
    ro.observe(el)
    return () => ro.disconnect()
  }, [])

  // Fit the data bounds into the canvas once; the view then pans and zooms on top of it.
  const fit = useMemo(() => {
    const xs = points.map(p => p.x), ys = points.map(p => p.y)
    const minX = Math.min(...xs), maxX = Math.max(...xs), minY = Math.min(...ys), maxY = Math.max(...ys)
    const pad = 70
    const s = Math.min((size.w - 2 * pad) / Math.max(maxX - minX, 1e-6), (size.h - 2 * pad) / Math.max(maxY - minY, 1e-6))
    return { s, cx: (minX + maxX) / 2, cy: (minY + maxY) / 2 }
  }, [points, size])
  const toScreen = useCallback(
    (x: number, y: number) => [
      (x - fit.cx) * fit.s * view.k + size.w / 2 + view.tx,
      (y - fit.cy) * fit.s * view.k + size.h / 2 + view.ty,
    ] as const,
    [fit, view, size],
  )

  // Glide the camera (about 450 ms) to a target view.
  const anim = useRef<number | null>(null)
  const viewRef = useRef(view)
  viewRef.current = view
  const glide = useCallback((to: View) => {
    if (anim.current) cancelAnimationFrame(anim.current)
    const from = viewRef.current, t0 = performance.now()
    const step = (now: number) => {
      const t = Math.min(1, (now - t0) / 450), e = 1 - (1 - t) ** 3 // ease-out cubic
      setView({ k: from.k + (to.k - from.k) * e, tx: from.tx + (to.tx - from.tx) * e, ty: from.ty + (to.ty - from.ty) * e })
      anim.current = t < 1 ? requestAnimationFrame(step) : null
    }
    anim.current = requestAnimationFrame(step)
  }, [])
  useEffect(() => () => { if (anim.current) cancelAnimationFrame(anim.current) }, [])

  // When a search or filter narrows the map, frame the matching items; when it is cleared, show all.
  const activeKey = filtered ? [...active].sort().join(',') : ''
  useEffect(() => {
    if (!activeKey) { glide({ k: 1, tx: 0, ty: 0 }); return }
    const on = points.filter(p => active.has(p.id))
    if (!on.length) return
    const xs = on.map(p => (p.x - fit.cx) * fit.s), ys = on.map(p => (p.y - fit.cy) * fit.s)
    const minX = Math.min(...xs), maxX = Math.max(...xs), minY = Math.min(...ys), maxY = Math.max(...ys)
    const pad = 110 // room for labels and the legend
    const k = Math.min(4, Math.max(0.6, Math.min((size.w - 2 * pad) / Math.max(maxX - minX, 1), (size.h - 2 * pad) / Math.max(maxY - minY, 1))))
    glide({ k, tx: -((minX + maxX) / 2) * k, ty: -((minY + maxY) / 2) * k })
  }, [activeKey]) // reframe only when the set of matches changes

  useEffect(() => {
    const c = canvas.current
    if (!c) return
    const dpr = window.devicePixelRatio || 1
    c.width = Math.round(size.w * dpr)
    c.height = Math.round(size.h * dpr)
    const g = c.getContext('2d')!
    g.setTransform(dpr, 0, 0, dpr, 0, 0)
    g.clearRect(0, 0, size.w, size.h)
    const screen = points.map(p => ({ p, xy: toScreen(p.x, p.y), on: active.has(p.id) }))

    // 1. Density: a soft glow per point in its colour, so groups read as regions.
    const glow = 38 * Math.min(2, Math.sqrt(view.k))
    for (const { p, xy, on } of screen) {
      if (filtered && !on) continue
      const grad = g.createRadialGradient(xy[0], xy[1], 0, xy[0], xy[1], glow)
      grad.addColorStop(0, colorOf(p) + '30')
      grad.addColorStop(1, colorOf(p) + '00')
      g.fillStyle = grad
      g.fillRect(xy[0] - glow, xy[1] - glow, glow * 2, glow * 2)
    }
    // 2. Points: dimmed ones first, so active and selected points sit on top.
    const order = [...screen].sort((a, b) => Number(a.on) - Number(b.on) || Number(a.p.id === selected) - Number(b.p.id === selected))
    for (const { p, xy, on } of order) {
      const big = p.id === hoverId || p.id === selected
      g.globalAlpha = filtered && !on ? 0.18 : 1
      g.beginPath()
      g.arc(xy[0], xy[1], big ? R + 2.5 : R, 0, Math.PI * 2)
      g.fillStyle = colorOf(p)
      g.fill()
      g.lineWidth = big ? 2 : 1.25
      g.strokeStyle = p.id === selected ? '#1c1917' : '#ffffff'
      g.stroke()
    }
    g.globalAlpha = 1

    // 3. Labels without overlaps: group names first, then item titles once zoomed in enough to read them.
    const taken: Box[] = screen.map(({ xy }) => ({ x: xy[0] - R, y: xy[1] - R, w: 2 * R, h: 2 * R }))
    const label = (text: string, x: number, y: number, font: string, color: string, force = false) => {
      g.font = font
      const w = g.measureText(text).width
      const box = { x: x - w / 2 - 3, y: y - 9, w: w + 6, h: 18 }
      if (!force && overlaps(box, taken)) return false
      taken.push(box)
      g.lineJoin = 'round'
      g.lineWidth = 4
      g.strokeStyle = 'rgba(255,255,255,0.92)'
      g.strokeText(text, x - w / 2, y + 4)
      g.fillStyle = color
      g.fillText(text, x - w / 2, y + 4)
      return true
    }
    const short = (t: string, n: number) => (t.length > n ? t.slice(0, n - 1).trimEnd() + '…' : t)
    for (const c of [...clusters].sort((a, b) => b.size - a.size)) {
      const [x, y] = toScreen(c.center[0], c.center[1])
      if (!label(short(c.label, 34), x, y - 18, '600 13px system-ui, sans-serif', '#1c1917')) label(short(c.label, 34), x, y + 22, '600 13px system-ui, sans-serif', '#1c1917')
    }
    const showTitles = view.k >= 1.6 || points.length <= 30
    if (showTitles) {
      for (const { p, xy, on } of screen) {
        if (filtered && !on) continue
        label(short(p.title ?? TYPE_LABEL[p.type], 28), xy[0], xy[1] + 15, '11px system-ui, sans-serif', '#57534e')
      }
    }
    const sel = screen.find(s => s.p.id === selected)
    if (sel) label(short(sel.p.title ?? '', 44), sel.xy[0], sel.xy[1] - 17, '600 12px system-ui, sans-serif', '#1c1917', true)
  }, [points, clusters, active, filtered, selected, hoverId, colorOf, size, view, toScreen])

  const nearest = (mx: number, my: number) => {
    let best: MapPoint | null = null, bd = (R + 6) ** 2
    for (const p of points) {
      const [x, y] = toScreen(p.x, p.y)
      const dd = (x - mx) ** 2 + (y - my) ** 2
      if (dd < bd) { bd = dd; best = p }
    }
    return best
  }
  const local = (e: { clientX: number; clientY: number }) => {
    const r = canvas.current!.getBoundingClientRect()
    return [e.clientX - r.left, e.clientY - r.top] as const
  }
  const zoomAt = (mx: number, my: number, factor: number) =>
    setView(v => {
      const k = Math.min(24, Math.max(0.5, v.k * factor))
      const f = k / v.k
      // keep the point under the cursor still while zooming
      return { k, tx: (mx - size.w / 2) * (1 - f) + v.tx * f, ty: (my - size.h / 2) * (1 - f) + v.ty * f }
    })

  useEffect(() => {
    const c = canvas.current
    if (!c) return
    const onWheel = (e: WheelEvent) => {
      e.preventDefault() // the page must not scroll while zooming the map
      const [mx, my] = local(e)
      zoomAt(mx, my, Math.exp(-e.deltaY * 0.0015))
    }
    c.addEventListener('wheel', onWheel, { passive: false })
    return () => c.removeEventListener('wheel', onWheel)
  })

  return (
    <div ref={wrap} className="relative h-[62vh] min-h-[420px] w-full">
      <canvas
        ref={canvas}
        tabIndex={0}
        role="img"
        aria-label={`Map of ${points.length} saved items in ${clusters.length} groups. The list below the map shows the same items.`}
        className={cn('absolute inset-0 h-full w-full outline-none', hoverId ? 'cursor-pointer' : 'cursor-grab active:cursor-grabbing')}
        style={{ width: size.w, height: size.h }}
        onPointerDown={e => { drag.current = { x: e.clientX, y: e.clientY, moved: false }; e.currentTarget.setPointerCapture(e.pointerId) }}
        onPointerMove={e => {
          const dr = drag.current
          if (dr) {
            const dx = e.clientX - dr.x, dy = e.clientY - dr.y
            if (dr.moved || Math.abs(dx) + Math.abs(dy) > 3) {
              dr.moved = true
              dr.x = e.clientX
              dr.y = e.clientY
              setView(v => ({ ...v, tx: v.tx + dx, ty: v.ty + dy }))
              onHover(null)
              return
            }
          }
          const [mx, my] = local(e)
          const p = nearest(mx, my)
          setHoverId(p?.id ?? null)
          onHover(p ? { p, x: mx, y: my } : null)
        }}
        onPointerUp={e => {
          const dr = drag.current
          drag.current = null
          if (dr && !dr.moved) onSelect(nearest(...local(e))?.id ?? null)
        }}
        onPointerLeave={() => { setHoverId(null); onHover(null) }}
        onDoubleClick={e => { const p = nearest(...local(e)); if (p) onOpen(p.id) }}
        onKeyDown={e => {
          if (e.key === 'r' || e.key === 'R') glide({ k: 1, tx: 0, ty: 0 })
          if (e.key === 'Escape') onSelect(null)
          if (e.key === '+' || e.key === '=') zoomAt(size.w / 2, size.h / 2, 1.4)
          if (e.key === '-') zoomAt(size.w / 2, size.h / 2, 1 / 1.4)
        }}
      />
      <div className="absolute bottom-3 right-3 flex flex-col overflow-hidden rounded-lg border bg-background shadow-sm">
        <button type="button" aria-label="Zoom in" onClick={() => zoomAt(size.w / 2, size.h / 2, 1.4)} className="grid size-8 cursor-pointer place-items-center hover:bg-muted"><Plus className="size-4" /></button>
        <button type="button" aria-label="Zoom out" onClick={() => zoomAt(size.w / 2, size.h / 2, 1 / 1.4)} className="grid size-8 cursor-pointer place-items-center border-t hover:bg-muted"><Minus className="size-4" /></button>
        <button type="button" aria-label="Reset view" onClick={() => glide({ k: 1, tx: 0, ty: 0 })} className="grid size-8 cursor-pointer place-items-center border-t hover:bg-muted"><Maximize2 className="size-4" /></button>
      </div>
    </div>
  )
}
