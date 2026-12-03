import { Check, Copy, KeyRound, Loader2, Trash2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { useCreateToken, useRevokeToken, useTokens } from '@/api/hooks'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { timeAgo } from '@/lib/format'
import { EmptyState, ErrorNotice, PageHeader } from '../components/common'
import { useSession } from '../session'

/** The MCP endpoint, from HYPERMIND_API_ADDR (or HYPERMIND_MCP_URL) at build time; see vite.config.ts. */
const MCP_URL: string = import.meta.env.VITE_MCP_URL

const KIRO = `{
  "mcpServers": {
    "hypermind": {
      "url": "${MCP_URL}",
      "headers": { "Authorization": "Bearer \${HYPERMIND_TOKEN}" }
    }
  }
}`

const OPENCODE = `{
  "$schema": "https://opencode.ai/config.json",
  "mcp": {
    "servers": {
      "hypermind": {
        "type": "remote",
        "url": "${MCP_URL}",
        "oauth": false,
        "headers": { "Authorization": "Bearer {env:HYPERMIND_TOKEN}" }
      }
    }
  }
}`

function CopyBlock({ label, text }: { label: string; text: string }) {
  const [done, setDone] = useState(false)
  return (
    <div className="space-y-1.5">
      <div className="flex items-center justify-between">
        <span className="text-sm font-medium">{label}</span>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          onClick={() => {
            void navigator.clipboard.writeText(text).then(() => {
              setDone(true)
              setTimeout(() => setDone(false), 1500)
            })
          }}
        >
          {done ? <Check /> : <Copy />} {done ? 'Copied' : 'Copy'}
        </Button>
      </div>
      <pre className="overflow-x-auto rounded-lg border border-border bg-muted p-3 text-xs">{text}</pre>
    </div>
  )
}

/** MCP tokens (docs/09-web-app.md): create (shown once), list, revoke, and client config snippets. */
export function TokensPage() {
  const { team } = useSession()
  const tokens = useTokens(team.id)
  const create = useCreateToken()
  const revoke = useRevokeToken()
  const [name, setName] = useState('')
  const [fresh, setFresh] = useState<string | null>(null)

  function submit(e: FormEvent) {
    e.preventDefault()
    create.mutate(name.trim(), {
      onSuccess: r => {
        setFresh(r.token)
        setName('')
      },
    })
  }

  return (
    <div className="mx-auto max-w-3xl space-y-5">
      <PageHeader title="MCP tokens" description={`Let OpenCode or Kiro read ${team.name}'s saved docs, skills and references before they write code.`} />

      <Card>
        <CardHeader>
          <CardTitle>Create a token</CardTitle>
        </CardHeader>
        <CardContent className="space-y-4">
          <form onSubmit={submit} className="flex gap-2">
            <Input value={name} onChange={e => setName(e.target.value)} placeholder="e.g. Kiro on my laptop" aria-label="Token name" maxLength={80} />
            <Button type="submit" disabled={!name.trim() || create.isPending}>
              {create.isPending && <Loader2 className="animate-spin" />} Create
            </Button>
          </form>
          <ErrorNotice error={create.error} />
          {fresh && (
            <div role="status" className="space-y-2 rounded-lg border border-warning/30 bg-warning-soft p-3">
              <p className="text-sm font-medium text-warning">Copy this token now. It is shown only once and only its hash is stored.</p>
              <CopyBlock label="Token" text={fresh} />
              <p className="text-xs text-muted-foreground">
                Set it as the environment variable <code>HYPERMIND_TOKEN</code> on the machine that runs your AI tool. Never commit it.
              </p>
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Your tokens</CardTitle>
          <CardDescription>Revoking takes effect on the next request.</CardDescription>
        </CardHeader>
        <CardContent>
          <ErrorNotice error={tokens.error ?? revoke.error} />
          {tokens.data?.length === 0 ? (
            <EmptyState icon={KeyRound}>No tokens yet.</EmptyState>
          ) : (
            <ul className="divide-y divide-border">
              {tokens.data?.map(t => (
                <li key={t.id} className="flex items-center gap-3 py-2.5 text-sm">
                  <KeyRound className="size-4 shrink-0 text-nav-icon" />
                  <span className="min-w-0 flex-1">
                    <span className="block truncate font-medium">{t.name}</span>
                    <span className="block text-xs text-muted-foreground">
                      <code>{t.prefix}…</code> · created {timeAgo(t.created_at)} · {t.last_used_at ? `last used ${timeAgo(t.last_used_at)}` : 'never used'}
                    </span>
                  </span>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    aria-label={`Revoke ${t.name}`}
                    disabled={revoke.isPending}
                    onClick={() => {
                      if (window.confirm(`Revoke "${t.name}"? Tools using it stop working.`)) revoke.mutate(t.id)
                    }}
                  >
                    <Trash2 /> Revoke
                  </Button>
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Connect your AI tool</CardTitle>
          <CardDescription>Both read the token from HYPERMIND_TOKEN. Add the rule file from tools/agent-config so the agent calls ground first.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <CopyBlock label="Kiro: .kiro/settings/mcp.json" text={KIRO} />
          <CopyBlock label="OpenCode: opencode.json" text={OPENCODE} />
        </CardContent>
      </Card>
    </div>
  )
}