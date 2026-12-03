import { Menu, Plus, Search } from 'lucide-react'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'

/** Top bar: search box (Ctrl/Cmd+K) that opens the search page, and a quick Save button. */
export function Topbar({ onOpenSidebar }: { onOpenSidebar: () => void }) {
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [q, setQ] = useState(params.get('q') ?? '')
  const ref = useRef<HTMLInputElement>(null)

  useEffect(() => {
    function onKeyDown(e: KeyboardEvent) {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        ref.current?.focus()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [])

  function submit(e: FormEvent) {
    e.preventDefault()
    if (q.trim()) navigate(`/search?q=${encodeURIComponent(q.trim())}`)
  }

  return (
    <header className="flex h-[58px] shrink-0 items-center gap-4 border-b border-border bg-card px-4 lg:px-6">
      <Button type="button" variant="ghost" size="icon" aria-label="Open navigation" onClick={onOpenSidebar} className="lg:hidden">
        <Menu className="size-5" />
      </Button>
      <form onSubmit={submit} role="search" className="relative w-full max-w-[420px]">
        <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-nav-muted" />
        <Input
          ref={ref}
          value={q}
          onChange={e => setQ(e.target.value)}
          placeholder="Search your team's memory"
          aria-label="Search"
          className="h-[38px] rounded-[6px] pr-12 pl-[34px]"
        />
        <kbd className="pointer-events-none absolute top-1/2 right-2.5 hidden -translate-y-1/2 rounded-[5px] border border-border px-1.5 text-[11px] text-nav-icon sm:block">
          Ctrl K
        </kbd>
      </form>
      <Button asChild size="sm" className="ml-auto">
        <Link to="/save" className="no-underline">
          <Plus /> Save
        </Link>
      </Button>
    </header>
  )
}