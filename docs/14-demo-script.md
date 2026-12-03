# 14 — Demo Script (target: 5 minutes)

## Setup before the demo

- ≥ 50 real items saved by the 4 members (reels, X/Threads/Reddit/dev.to posts, articles,
  UI screenshots, the Next.js installation docs page, `ponytail.md`, `hairlineskill.md`).
- Map computed. Web app open on `/map`. An iPhone and an Android phone ready.
- Two empty project folders on a laptop: `demo-without/` (no HyperMind MCP) and
  `demo-with/` (HyperMind MCP + rule file). Same AI tool, same model, same prompt.
- Backup screen recording of the full demo in case of network failure.

## Script

| Time | Step | What the audience sees |
|------|------|------------------------|
| 0:00 | **Problem** (1 slide) | "We save hundreds of reels, posts and docs. We never find them, our team never sees them, and our AI tools guess instead of using them." |
| 0:30 | **Save from phones** | iPhone: share an Instagram reel. Android: share an X post + screenshot. Both show "Saved". |
| 1:00 | **Live library** | Web library updates live; the reel moves Processing → Ready; the X post shows "Partial" honestly |
| 1:30 | **Search inside a reel** | Search a phrase spoken in the reel → result jumps to the timestamp |
| 2:00 | **Search UI by description** | Search "dark coming soon page with countdown" → screenshots found by look and OCR |
| 2:20 | **Map** | Zoom the map: clusters "Coming-soon pages", "Next.js docs", "AI tools reels"; colour by member shows everyone's saves mixed |
| 3:00 | **AI tool without HyperMind** | Prompt: *"Set up a Next.js app and build a coming-soon page."* Show output: generic design; setup from model memory |
| 3:45 | **AI tool with HyperMind** | Same prompt. Show the `ground` call in the activity log; output follows `ponytail.md`, uses the saved Next.js steps, cites sources |
| 4:30 | **Close** | Side-by-side screenshots; "Every piece exists somewhere; HyperMind connects team capture → understanding → AI grounding." |

## Honesty rules for the demo

- Do not claim the "without" result is always worse; show what actually happened in the
  recorded runs.
- If an item is partial (e.g. X post), say why (platform restrictions).
- Mention existing tools (Raindrop, Context7, Supermemory, Savee) when asked; the problem
  statement lists them.
