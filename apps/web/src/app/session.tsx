import { createContext, useContext } from 'react'
import type { Me, TeamWithRole } from '@/api/types'

export type AppSession = {
  me: Me
  team: TeamWithRole
  setTeam: (id: string) => void
  signOut: () => void
}

export const SessionContext = createContext<AppSession | null>(null)

export function useSession(): AppSession {
  const s = useContext(SessionContext)
  if (!s) throw new Error('useSession outside SessionContext')
  return s
}