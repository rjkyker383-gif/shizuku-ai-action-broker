package com.rjkyker.shizukuai.broker.server

import org.json.JSONArray
import org.json.JSONObject

/**
 * Stateless JSON-RPC MCP endpoint for the local BrokerServer.
 *
 * Exposes only structured, allow-listed operations. Raw shell and device-admin
 * operations are intentionally not published as MCP tools.
 */
object McpProtocol {
    private const val PROTOCOL_VERSION = "2025-03-26"
    private const val SERVER_NAME = "shizuku-ai-action-broker"

    fun handle(request: JSONObject, router: ActionRouter, health: JSONObject): JSONObject? {
        val id = request.opt("id")
        val method = request.optString("method", "")
        val params = request.optJSONObject("params") ?: JSONObject()

        if (id == null || id == JSONObject.NULL) {
            // MCP notifications intentionally have no JSON-RPC response.
            return null
        }

        return when (method) {
            "initialize" -> success(id, JSONObject()
                .put("protocolVersion", PROTOCOL_VERSION)
                .put("capabilities", JSONObject()
                    .put("tools", JSONObject().put("listChanged", false))
                    .put("resources", JSONObject().put("subscribe", false).put("listChanged", false)))
                .put("serverInfo", JSONObject()
                    .put("name", SERVER_NAME)
                    .put("version", "1.6.0")))
            "ping" -> success(id, JSONObject())
            "tools/list" -> success(id, JSONObject().put("tools", toolDefinitions()))
            "resources/list" -> success(id, JSONObject().put("resources", JSONArray()))
            "tools/call" -> callTool(id, params, router, health)
            else -> failure(id, -32601, "Method not found: $method")
        }
    }

    private fun callTool(
        id: Any,
        params: JSONObject,
        router: ActionRouter,
        health: JSONObject
    ): JSONObject {
        val name = params.optString("name", "")
        val args = params.optJSONObject("arguments") ?: JSONObject()
        val result = when (name) {
            "device.health" -> health
            "device.ui_snapshot" -> router.route(JSONObject()
                .put("op", "ui_dump")
                .put("maxNodes", args.optInt("maxNodes", 200).coerceIn(1, 200)))
            "device.tap_text" -> {
                val text = args.optString("text", "").take(300)
                if (text.isBlank()) return toolError(id, "text is required")
                router.route(JSONObject().put("op", "tap").put("text", text))
            }
            "device.tap_coordinates" -> {
                if (!args.has("x") || !args.has("y")) return toolError(id, "x and y are required")
                val x = args.optDouble("x", Double.NaN)
                val y = args.optDouble("y", Double.NaN)
                if (x.isNaN() || y.isNaN() || x < 0 || y < 0) return toolError(id, "x and y must be non-negative numbers")
                router.route(JSONObject().put("op", "tap").put("x", x).put("y", y))
            }
            "device.swipe" -> {
                val keys = arrayOf("x1", "y1", "x2", "y2")
                if (keys.any { !args.has(it) }) return toolError(id, "x1, y1, x2 and y2 are required")
                val values = keys.map { args.optDouble(it, Double.NaN) }
                if (values.any { it.isNaN() || it < 0 }) return toolError(id, "swipe coordinates must be non-negative numbers")
                router.route(JSONObject()
                    .put("op", "swipe")
                    .put("x1", values[0]).put("y1", values[1])
                    .put("x2", values[2]).put("y2", values[3])
                    .put("durationMs", args.optLong("durationMs", 300L).coerceIn(50L, 3000L)))
            }
            "device.type_text" -> {
                val text = args.optString("text", "")
                if (text.isEmpty()) return toolError(id, "text is required")
                if (text.length > 500) return toolError(id, "text exceeds 500 characters")
                router.route(JSONObject().put("op", "text").put("text", text))
            }
            "device.key" -> {
                val key = args.optString("key", "").lowercase()
                if (key !in setOf("back", "home")) return toolError(id, "key must be back or home")
                router.route(JSONObject().put("op", "key").put("key", key))
            }
            "device.open_accessibility_settings" ->
                router.route(JSONObject().put("op", "launch").put("action", "android.settings.ACCESSIBILITY_SETTINGS"))
            "broker.open" ->
                router.route(JSONObject().put("op", "launch").put("package", "com.rjkyker.shizukuai.broker"))
            else -> return toolError(id, "Tool not found or not exposed: $name")
        }

        val isError = !result.optBoolean("ok", true)
        return success(id, JSONObject()
            .put("content", JSONArray().put(JSONObject()
                .put("type", "text")
                .put("text", result.toString())))
            .put("structuredContent", result)
            .put("isError", isError))
    }

    private fun toolError(id: Any, message: String): JSONObject =
        success(id, JSONObject()
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", message)))
            .put("isError", true))

    private fun toolDefinitions(): JSONArray {
        val tools = JSONArray()
        tools.put(tool("device.health", "Read Shizuku Binder, permission, backend UID, broker server and AccessibilityService status.", emptySchema()))
        tools.put(tool("device.ui_snapshot", "Read a bounded accessibility UI snapshot. No UI is changed.", objectSchema(
            properties = JSONObject().put("maxNodes", numberProperty("Maximum nodes, 1–200")),
            required = JSONArray()
        )))
        tools.put(tool("device.tap_text", "Tap a visible UI element by its accessible text. This changes the foreground UI.", objectSchema(
            properties = JSONObject().put("text", stringProperty("Visible label to tap")),
            required = JSONArray().put("text")
        )))
        tools.put(tool("device.tap_coordinates", "Tap the screen at pixel coordinates. This changes the foreground UI.", objectSchema(
            properties = JSONObject().put("x", numberProperty("Horizontal screen coordinate"))
                .put("y", numberProperty("Vertical screen coordinate")),
            required = JSONArray().put("x").put("y")
        )))
        tools.put(tool("device.swipe", "Perform a bounded screen swipe gesture.", objectSchema(
            properties = JSONObject().put("x1", numberProperty("Start X"))
                .put("y1", numberProperty("Start Y"))
                .put("x2", numberProperty("End X"))
                .put("y2", numberProperty("End Y"))
                .put("durationMs", numberProperty("Duration, 50–3000 ms")),
            required = JSONArray().put("x1").put("y1").put("x2").put("y2")
        )))
        tools.put(tool("device.type_text", "Enter text into the currently focused editable field. Maximum 500 characters.", objectSchema(
            properties = JSONObject().put("text", stringProperty("Text to enter")),
            required = JSONArray().put("text")
        )))
        tools.put(tool("device.key", "Send the Back or Home global navigation action.", objectSchema(
            properties = JSONObject().put("key", JSONObject()
                .put("type", "string")
                .put("enum", JSONArray().put("back").put("home"))),
            required = JSONArray().put("key")
        )))
        tools.put(tool("device.open_accessibility_settings", "Open Android Accessibility settings. You must enable the broker service manually.", emptySchema()))
        tools.put(tool("broker.open", "Open Shizuku AI Action Broker so you can review status and approve its Shizuku permission request.", emptySchema()))
        return tools
    }

    private fun tool(name: String, description: String, schema: JSONObject): JSONObject =
        JSONObject().put("name", name).put("description", description).put("inputSchema", schema)

    private fun emptySchema(): JSONObject = objectSchema(JSONObject(), JSONArray())

    private fun objectSchema(
        properties: JSONObject,
        required: JSONArray
    ): JSONObject = JSONObject()
        .put("type", "object")
        .put("properties", properties)
        .put("required", required)
        .put("additionalProperties", false)

    private fun objectSchema(properties: JSONObject): JSONObject = objectSchema(properties, JSONArray())

    private fun stringProperty(description: String): JSONObject =
        JSONObject().put("type", "string").put("description", description)

    private fun numberProperty(description: String): JSONObject =
        JSONObject().put("type", "number").put("description", description)

    private fun success(id: Any, result: JSONObject): JSONObject =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)

    private fun failure(id: Any, code: Int, message: String): JSONObject =
        JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message))
}
