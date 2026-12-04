import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './app/App'
import './styles/tailwind.css'
import { session } from './api/client'

// The Android app shows /embed/map in a WebView and passes its session in the URL fragment
// (#token=…&team=…). Fragments are never sent to a server; store them and remove them from the URL.
if (location.pathname.startsWith('/embed/') && location.hash.includes('token=')) {
  const p = new URLSearchParams(location.hash.slice(1))
  const token = p.get('token')
  const team = p.get('team')
  if (token) session.setToken(token)
  if (team) session.setTeam(team)
  history.replaceState(null, '', location.pathname + location.search)
}

const root = document.getElementById('root')
if (!root) throw new Error('Missing application root')
createRoot(root).render(
  <StrictMode>
    <App />
  </StrictMode>,
)