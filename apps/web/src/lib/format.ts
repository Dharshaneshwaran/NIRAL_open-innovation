import type { ItemType } from '@/api/types'

export const TYPE_LABEL: Record<ItemType, string> = {
  article: 'Article',
  docs: 'Docs',
  page: 'Page',
  reel: 'Reel',
  video: 'Video',
  social_post: 'Post',
  skill: 'Skill',
  ui_reference: 'UI reference',
  repo: 'Repo',
  document: 'Document',
  unknown: 'Link',
}

export function timeAgo(iso: string): string {
  const s = Math.max(0, (Date.now() - new Date(iso).getTime()) / 1000)
  if (s < 60) return 'just now'
  if (s < 3600) return `${Math.floor(s / 60)} min ago`
  if (s < 86400) return `${Math.floor(s / 3600)} h ago`
  return new Date(iso).toLocaleDateString()
}