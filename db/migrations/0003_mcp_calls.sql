-- 0003_mcp_calls.sql
-- Log of every MCP tool call (docs/06-mcp-and-agents.md section 6). Input is truncated to 500 characters.
CREATE TABLE mcp_calls (
  id            bigserial PRIMARY KEY,
  team_id       uuid NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  token_id      uuid REFERENCES api_tokens(id) ON DELETE SET NULL,
  user_id       text NOT NULL,
  tool          text NOT NULL,
  input         text NOT NULL,
  result_count  int NOT NULL DEFAULT 0,
  latency_ms    int NOT NULL,
  ok            boolean NOT NULL,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX mcp_calls_team_idx ON mcp_calls(team_id, created_at DESC);
