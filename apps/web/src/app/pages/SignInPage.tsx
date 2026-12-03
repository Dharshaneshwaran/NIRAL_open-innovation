import { Brain, Loader2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { api, errorMessage, session } from '@/api/client'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'

type LoginResponse = { token: string; expires_at: string }

/** Email/password sign-in (ADR 0009). The session token is kept in sessionStorage only. */
export function SignInPage({ onSignedIn }: { onSignedIn: () => void }) {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const r = await api<LoginResponse>('/v1/auth/login', {
        method: 'POST',
        team: false,
        body: JSON.stringify({ email: email.trim(), password }),
      })
      session.setToken(r.token)
      onSignedIn()
    } catch (err) {
      session.clear()
      setError(errorMessage(err) === 'Your session is not valid. Sign in again.' ? 'Wrong email or password.' : errorMessage(err))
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
            <CardDescription>Use your team account.</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form onSubmit={submit} className="space-y-3">
            <Input type="email" value={email} onChange={e => setEmail(e.target.value)} placeholder="Email" aria-label="Email" autoComplete="email" autoFocus required />
            <Input type="password" value={password} onChange={e => setPassword(e.target.value)} placeholder="Password" aria-label="Password" autoComplete="current-password" required />
            {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
            <Button type="submit" className="w-full" disabled={busy || !email.trim() || !password}>
              {busy && <Loader2 className="animate-spin" />} Sign in
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}