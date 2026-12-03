# Connect an AI coding tool to HyperMind (docs/06-mcp-and-agents.md)

1. In the web app open **MCP tokens**, create a token and copy it (shown once).
2. Set it as an environment variable on the machine that runs the tool, never in a file in git:
   - PowerShell (current user, permanent): `[Environment]::SetEnvironmentVariable('HYPERMIND_TOKEN', '<token>', 'User')`, then restart the tool.
   - macOS/Linux shell profile: `export HYPERMIND_TOKEN=<token>`.
3. Copy the config for your tool into **your project**:

| Tool | Copy | To |
|------|------|----|
| Kiro | `kiro/settings/mcp.json` | `.kiro/settings/mcp.json` (workspace) or `~/.kiro/settings/mcp.json` (user) |
| Kiro | `kiro/steering/hypermind.md` | `.kiro/steering/hypermind.md` |
| OpenCode | `opencode/opencode.json` | `opencode.json` in the project root (OpenCode V2 shape: `mcp.servers`) |
| OpenCode | `rule.md` | append to the project's `AGENTS.md` |

Change the `url` if the API does not run at `http://127.0.0.1:8080`. The MCP server only accepts
loopback `Host` headers until the API has a public host (D2).

Config shapes are from the tools' docs, read on 2026-12-03: kiro.dev/docs/mcp/configuration
(`url`, `headers`, `${VAR}` expansion) and opencode.ai/docs/mcp-servers (`type: "remote"`,
`oauth: false`, `{env:VAR}`). The server was tested end to end with the official MCP Python SDK
(`mcp` 2.3.0); not yet hands-on inside Kiro or OpenCode (15-open-decisions V7, V9).