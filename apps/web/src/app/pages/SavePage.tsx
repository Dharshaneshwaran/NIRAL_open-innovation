import { CheckCircle2, Link2, Loader2, StickyNote } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { ApiError, errorMessage } from '@/api/client'
import { useSaveItem } from '@/api/hooks'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input, Textarea } from '@/components/ui/input'
import { cn } from '@/lib/utils'
import { PageHeader } from '../components/common'

type Mode = 'links' | 'text'
type Outcome = { input: string; ok: boolean; message: string; itemId?: string }

const MAX_LINKS = 20

function parseTags(raw: string): string[] {
  return [...new Set(raw.split(/[,\s]+/).map(t => t.replace(/^#/, '').trim()).filter(Boolean))].slice(0, 20)
}

/** Save page (docs/09-web-app.md): paste one link per line, or write a text note. */
export function SavePage() {
  const save = useSaveItem()
  const [mode, setMode] = useState<Mode>('links')
  const [links, setLinks] = useState('')
  const [text, setText] = useState('')
  const [note, setNote] = useState('')
  const [tags, setTags] = useState('')
  const [busy, setBusy] = useState(false)
  const [outcomes, setOutcomes] = useState<Outcome[]>([])

  const urls = links.split('\n').map(l => l.trim()).filter(Boolean)
  const canSubmit = !busy && (mode === 'links' ? urls.length > 0 && urls.length <= MAX_LINKS : text.trim().length > 0)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    const extra = { note: note.trim() || undefined, tags: parseTags(tags) }
    const inputs = mode === 'links' ? urls : [text.trim()]
    const results: Outcome[] = []
    for (const input of inputs) {
      try {
        const r = await save.mutateAsync(mode === 'links' ? { url: input, ...extra } : { text: input, ...extra })
        results.push({ input, ok: true, message: 'Saved, processing now', itemId: r.item.id })
      } catch (err) {
        const dup = err instanceof ApiError && err.code === 'duplicate' ? String(err.details.existing_item_id ?? '') : ''
        results.push({ input, ok: false, message: dup ? 'Already saved in this team' : errorMessage(err), itemId: dup || undefined })
      }
    }
    setOutcomes(results)
    if (results.every(r => r.ok)) {
      setLinks('')
      setText('')
      setNote('')
      setTags('')
    }
    setBusy(false)
  }

  return (
    <div className="mx-auto max-w-2xl space-y-5">
      <PageHeader title="Save" description="Links are read, split into passages and made searchable for the whole team." />

      <Card>
        <CardHeader>
          <div role="tablist" aria-label="What to save" className="flex gap-1 rounded-[10px] bg-muted p-1">
            {(
              [
                ['links', 'Links', Link2],
                ['text', 'Note', StickyNote],
              ] as const
            ).map(([value, label, Icon]) => (
              <button
                key={value}
                type="button"
                role="tab"
                aria-selected={mode === value}
                onClick={() => setMode(value)}
                className={cn(
                  'flex h-8 cursor-pointer items-center gap-1.5 rounded-[8px] px-3 text-sm transition-colors',
                  mode === value ? 'bg-card font-medium shadow-sm' : 'text-muted-foreground hover:text-foreground',
                )}
              >
                <Icon className="size-4" /> {label}
              </button>
            ))}
          </div>
        </CardHeader>
        <CardContent>
          <form onSubmit={submit} className="space-y-4">
            {mode === 'links' ? (
              <label className="block space-y-1.5">
                <span className="text-sm font-medium">Links, one per line</span>
                <Textarea
                  value={links}
                  onChange={e => setLinks(e.target.value)}
                  placeholder={'https://nextjs.org/docs/app/getting-started/installation\nhttps://dev.to/...'}
                  rows={5}
                  autoFocus
                />
                <span className={cn('block text-xs', urls.length > MAX_LINKS ? 'text-destructive' : 'text-muted-foreground')}>
                  {urls.length} link{urls.length === 1 ? '' : 's'} (up to {MAX_LINKS}). Articles, docs, web pages, GitHub repos,
                  Instagram reels and YouTube videos are read; other social posts and PDFs are saved but not read yet.
                </span>
              </label>
            ) : (
              <label className="block space-y-1.5">
                <span className="text-sm font-medium">Note</span>
                <Textarea value={text} onChange={e => setText(e.target.value)} placeholder="Something the team should remember" rows={5} autoFocus />
              </label>
            )}
            <div className="grid gap-4 sm:grid-cols-2">
              <label className="block space-y-1.5">
                <span className="text-sm font-medium">Your note (optional)</span>
                <Input value={note} onChange={e => setNote(e.target.value)} placeholder="Why it matters" maxLength={2000} />
              </label>
              <label className="block space-y-1.5">
                <span className="text-sm font-medium">Tags (optional)</span>
                <Input value={tags} onChange={e => setTags(e.target.value)} placeholder="nextjs, landing" />
              </label>
            </div>
            <div className="flex justify-end">
              <Button type="submit" disabled={!canSubmit}>
                {busy && <Loader2 className="animate-spin" />} Save
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      {outcomes.length > 0 && (
        <Card>
          <CardHeader>
            <CardTitle>Result</CardTitle>
            <CardDescription>{outcomes.filter(o => o.ok).length} of {outcomes.length} saved</CardDescription>
          </CardHeader>
          <CardContent>
            <ul className="divide-y divide-border">
              {outcomes.map((o, i) => (
                <li key={i} className="flex items-center gap-3 py-2 text-sm">
                  <CheckCircle2 className={cn('size-4 shrink-0', o.ok ? 'text-success' : 'text-muted-foreground')} />
                  <span className="min-w-0 flex-1 truncate" title={o.input}>{o.input}</span>
                  <span className={cn('shrink-0 text-xs', o.ok ? 'text-muted-foreground' : 'text-destructive')}>{o.message}</span>
                  {o.itemId && (
                    <Link to={`/items/${o.itemId}`} className="shrink-0 text-xs underline">
                      Open
                    </Link>
                  )}
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}
    </div>
  )
}