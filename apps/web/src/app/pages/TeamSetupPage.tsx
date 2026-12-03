import { Loader2, Users } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { errorMessage } from '@/api/client'
import { useCreateTeam } from '@/api/hooks'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'

/** First run: create a team (POST /v1/teams); the creator becomes its owner. */
export function TeamSetupPage({ onSignOut }: { onSignOut: () => void }) {
  const create = useCreateTeam()
  const [name, setName] = useState('')
  const [display, setDisplay] = useState('')

  function submit(e: FormEvent) {
    e.preventDefault()
    create.mutate({ name: name.trim(), display_name: display.trim() })
  }

  return (
    <div className="nav-canvas grid min-h-dvh place-items-center p-4">
      <Card className="w-full max-w-sm">
        <CardHeader className="flex-col items-start gap-3">
          <span className="grid size-9 place-items-center rounded-[10px] bg-nav-ink text-white">
            <Users className="size-4" />
          </span>
          <div className="space-y-1.5">
            <CardTitle>Create your team</CardTitle>
            <CardDescription>Everything saved in a team is shared with all its members.</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form onSubmit={submit} className="space-y-3">
            <Input value={name} onChange={e => setName(e.target.value)} placeholder="Team name" aria-label="Team name" maxLength={80} autoFocus />
            <Input value={display} onChange={e => setDisplay(e.target.value)} placeholder="Your name" aria-label="Your name" maxLength={80} />
            {create.error && <p role="alert" className="text-sm text-destructive">{errorMessage(create.error)}</p>}
            <Button type="submit" className="w-full" disabled={create.isPending || !name.trim() || !display.trim()}>
              {create.isPending && <Loader2 className="animate-spin" />} Create team
            </Button>
            <Button type="button" variant="ghost" className="w-full" onClick={onSignOut}>
              Sign out
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}