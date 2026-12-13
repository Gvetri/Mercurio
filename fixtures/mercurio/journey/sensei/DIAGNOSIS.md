# Droidsim parity campaign — per-test diagnosis

Baseline: 15/42 pass. 27 failures.

| journey | verify | bucket | first failing step |
|---|---|---|---|
| `accessibility-controls` | ok | id | tapOn                     8003 ms  text "Settings" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"search sessions\"", "\"ALL SESSIONS · 1\"" |
| `cache-clear-repopulates` | FAIL | id | extendedWaitUntil        30002 ms  text "gateway :: offline" not found after 30000 ms; screen=["mercurio", "::", "/", "search sessions", "ALL SESSIONS |
| `cache-run-isolation` | FAIL | id | extendedWaitUntil        30002 ms  text "Add gateway" not found after 30000 ms; screen=["Offline Session", "::", "USER", "Synthetic cached conversatio |
| `composer-stop` | FAIL | id | extendedWaitUntil        30005 ms  text ".*· streaming" not found after 30000 ms; screen=["Alpha Session", "::", "No messages yet", "This Session has  |
| `connection-removal-purge` | FAIL | id | tapOn                     8002 ms  text "Settings" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"search sessions\"", "\"ALL SESSIONS · 1\"" |
| `connection` | FAIL | id | tapOn                     8002 ms  text "Show credential" not found; screen=["\"\" desc=\"Back\"", "\"Add gateway\"", "\"Connect to your Gateway\"", " |
| `diagnostics-recording` | ok | id | tapOn                     8002 ms  text "Settings" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"search sessions\"", "\"ALL SESSIONS · 1\"" |
| `empty-sessions` | ok | id | tapOn                     8004 ms  text "Settings" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"search sessions\"", "\"ALL SESSIONS · 1\"" |
| `error-reporting` | FAIL | capability | openLink                   282 ms  openLink exited exit status: 2 |
| `explicit-retry` | FAIL | id | extendedWaitUntil        30004 ms  text ".*· failed" not found after 30000 ms; screen=["Retry Session", "::", "No messages yet", "This Session has no  |
| `failed-offline-send` | FAIL | id | extendedWaitUntil        30005 ms  text "Message was not sent. Your draft is preserved. Try again." not found after 30000 ms; screen=["Offline Session |
| `interrupted-sse-refetch` | FAIL | id | extendedWaitUntil        30003 ms  text ".*· failed" not found after 30000 ms; screen=["Alpha Session", "::", "No messages yet", "This Session has no  |
| `live-streaming` | FAIL | id | extendedWaitUntil        30002 ms  text "Receipt confirmed Igris here, ready." not found after 30000 ms; screen=["Alpha Session", "::", "No messages y |
| `model-picker-advertised` | FAIL | id | assertVisible             8002 ms  text "DeepSeek V4 Flash" not found after 8000 ms; screen=["Picker Session", "::", "No messages yet", "This Session  |
| `model-picker-refusal` | FAIL | id | repeat                    8058 ms  text "Server default" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"search sessions\"", "\"ALL SESSIONS  |
| `offline-cache-read` | FAIL | id | extendedWaitUntil        30003 ms  text "Add gateway" not found after 30000 ms; screen=["mercurio", "::", "/", "search sessions", "ALL SESSIONS · 1",  |
| `pagination-search` | ok | id | tapOn                     8004 ms  text "Clear search" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"Gamma\"", "\"×\"", "\"ALL SESSIONS · 1 |
| `run-control` | FAIL | id | extendedWaitUntil        30002 ms  text "APPROVAL NEEDED" not found after 30000 ms; screen=["Alpha Session", "::", "No messages yet", "This Session ha |
| `session-lifecycle` | FAIL | id | tapOn                     8003 ms  text "Session title" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"search sessions\"", "\"ALL SESSIONS · |
| `settings-cache-clear` | ok | id | tapOn                     8004 ms  text "Settings" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"search sessions\"", "\"PINNED\"", "\"Alpha |
| `settings` | ok | id | tapOn                     8003 ms  text "Settings" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"Alpha\"", "\"×\"", "\"PINNED\"", "\"Alpha  |
| `sse-idle-gap-streaming` | FAIL | id | extendedWaitUntil        30004 ms  text "First reply lands" not found after 30000 ms; screen=["Alpha Session", "::", "No messages yet", "This Session  |
| `steer-mid-run` | FAIL | id | extendedWaitUntil        30003 ms  text ".*· streaming" not found after 30000 ms; screen=["Steer Session", "::", "No messages yet", "This Session has  |
| `terminal-success` | FAIL | id | assertVisible             8002 ms  text "Stable result" not found after 8000 ms; screen=["Alpha Session", "::", "No messages yet", "This Session has n |
| `text-settings` | ok | id | tapOn                     8002 ms  text "Settings" not found; screen=["\"mercurio\"", "\"::\"", "\"/\"", "\"Text\"", "\"×\"", "\"ALL SESSIONS · 1\"",  |
| `unknown-run-closed` | FAIL | id | extendedWaitUntil        30002 ms  text "Checking the result of this send. No action needed." not found after 30000 ms; screen=["Alpha Session", "::", |
| `unknown-run-resolution` | FAIL | id | extendedWaitUntil        30004 ms  text "Checking the result of this send. No action needed." not found after 30000 ms; screen=["Alpha Session", "::", |