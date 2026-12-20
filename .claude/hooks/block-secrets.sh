#!/usr/bin/env bash
# PreToolUse hook: no tool may touch the files that hold real credentials.
#
# Why a hook and not only the deny rules in settings.json: a deny rule like
# Read(**/.env) stops the Read tool, but NOT a terminal command such as `cat .env`.
# This hook sees every Bash command and file path before it runs.
#
# Claude Code sends the planned tool call as JSON on stdin.
# Exit code 2 = block it; the message on stderr goes back to Claude so it picks another step.
python3 -I -c '
import json, re, sys
call = json.load(sys.stdin)
args = call.get("tool_input") or {}
target = " ".join(str(args.get(k, "")) for k in ("file_path", "path", "command", "pattern", "glob"))
if re.search(r"creads\.txt|(^|[/\s\"=])\.env(\.|\s|\"|$)", target):
    print("Blocked by .claude/hooks/block-secrets.sh: deploy/creads.txt and .env files hold real "
          "credentials and must not be read or changed by the agent.", file=sys.stderr)
    sys.exit(2)
'
