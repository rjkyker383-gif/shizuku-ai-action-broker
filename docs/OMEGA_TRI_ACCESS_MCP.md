# Ω Tri-Access MCP

The Shizuku AI Action Broker exposes three coordinated access planes:

1. **Shizuku Binder** — privileged Android operations only after the user approves the broker in Shizuku.
2. **AgentAccessibilityService** — screen snapshots and user-interface gestures only after the user manually enables the service in Android Accessibility settings.
3. **MCP** — a local Model Context Protocol interface that lets a compatible client discover and call a bounded set of broker tools.

The three planes are coordinated by the existing broker. MCP is an orchestration interface, not an Android permission and not a privilege bypass.

## Local endpoint

The broker binds only to `127.0.0.1:17999`.

- `GET /health` — broker, Shizuku Binder/permission and AccessibilityService status.
- `GET /ui` — bounded UI snapshot.
- `POST /action` — existing structured action router.
- `POST /mcp` — stateless JSON-RPC MCP endpoint (Streamable HTTP request/response; server-sent event streams are not implemented).

The endpoint is not exposed on the LAN or public internet. Browser CORS is limited to the Ω Studio development origin `http://127.0.0.1:8765` and `http://localhost:8765`.

## MCP lifecycle

The client sends `initialize` with protocol version `2025-03-26`, then `notifications/initialized`, then discovers tools with `tools/list`. Tool calls use `tools/call`. The server supports `ping`, `resources/list` (empty), and JSON-RPC errors for unknown methods.

## Exposed tools

| Tool | Purpose | Risk |
|---|---|---|
| `device.health` | Read Binder, permission, service and broker status | LOW |
| `device.ui_snapshot` | Read up to 200 accessibility nodes | LOW |
| `device.tap_text` | Tap an accessible label | MEDIUM |
| `device.tap_coordinates` | Tap screen coordinates | MEDIUM |
| `device.swipe` | Perform a bounded swipe | MEDIUM |
| `device.type_text` | Type up to 500 characters into focused input | MEDIUM |
| `device.key` | Back or Home only | MEDIUM |
| `device.open_accessibility_settings` | Open Android accessibility settings | MEDIUM |
| `broker.open` | Open the broker app for user review and permission approval | MEDIUM |

## Deliberately excluded

MCP does not expose arbitrary shell execution, package suspension, permission grants, device-owner administration, factory reset, account changes, or unrestricted file access. The existing broker action allow-list remains authoritative. Unknown operations fail closed.

## User approval

- Start Shizuku using its normal Android workflow.
- Open Shizuku AI Action Broker and tap its Shizuku permission request. Approve in the Shizuku UI.
- Open Android Accessibility settings and manually enable **Shizuku AI Broker / AgentAccessibilityService**.
- Return to Ω Studio and run **Check connections**. A disabled or unapproved plane is reported as unavailable; the bridge never silently enables it.

## Verification

Use `GET /health`, MCP `initialize`, `tools/list`, and `device.health`. Verify UI snapshot and gesture operations only after the accessibility service is enabled. The HTTP server is loopback-only.
