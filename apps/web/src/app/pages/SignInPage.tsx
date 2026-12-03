import { Brain, Loader2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { api, errorMessage, session } from '@/api/client'
import type { Me } from '@/api/types'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'

/**
 * Development sign-in: paste HYPERMIND_DEV_TOKEN from .env. Replaced by Neon Auth when V2 is
 * done (docs/architecture/12-security.md section 1). The token is kept in sessionStorage only.
 */
export function SignInPage({ onSignedIn }: { onSignedIn: () => void }) {
  const [token, setToken] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    session.setToken(token.trim())
    try {
      await api<Me>('/v1/me', { team: false })
      onSignedIn()
    } catch (err) {
      session.clear()
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="nav-canvas grid min-h-dvh place-items-center p-4">
      <Card className="w-full max-w-sm">
        <CardHeader className="flex-col items-start gap-3">
          <span className="grid size-9 place-items-center rounded-[10px] bg-nav-ink text-white">
            <Brain className="size-4" strokeWidth={2.25} />
          </span>
          <div className="space-y-1.5">
            <CardTitle>Sign in to HyperMind</CardTitle>
            <CardDescription>Development sign-in. Paste the token from your .env (HYPERMIND_DEV_TOKEN).</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form onSubmit={submit} className="space-y-3">
            <Input type="password" value={token} onChange={e => setToken(e.target.value)} placeholder="Development token" aria-label="Development token" autoComplete="off" autoFocus />
            {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
            <Button type="submit" className="w-full" disabled={busy || token.trim().length < 32}>
              {busy && <Loader2 className="animate-spin" />} Sign in
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}