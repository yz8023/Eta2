package io.github.mangi.eta.agent.mcp

import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.io.PipedInputStream
import java.io.PipedOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class McpStdioClientTest {

    @Test
    fun initializeListAndCallUseNewlineDelimitedJsonRpc() {
        val process = FakeMcpProcess { request ->
            when (request.getString("method")) {
                "initialize" -> JSONObject()
                    .put("protocolVersion", "2026-07-28")
                    .put("capabilities", JSONObject())
                    .put("serverInfo", JSONObject().put("name", "fake").put("version", "1.0.0"))
                "tools/list" -> JSONObject().put(
                    "tools",
                    JSONArray().put(
                        JSONObject()
                            .put("name", "echo")
                            .put("inputSchema", JSONObject().put("type", "object")),
                    ),
                )
                "tools/call" -> JSONObject().put(
                    "content",
                    JSONArray().put(JSONObject().put("type", "text").put("text", "pong")),
                )
                else -> JSONObject()
            }
        }
        McpStdioClient(process, clientName = "Eta2Test", clientVersion = "1").use { client ->
            val initialized = client.initialize()
            assertEquals("fake", initialized.getJSONObject("serverInfo").getString("name"))

            val tools = client.listTools().getJSONArray("tools")
            assertEquals(1, tools.length())
            assertEquals("echo", tools.getJSONObject(0).getString("name"))

            val called = client.callTool("echo", JSONObject().put("value", 1))
            assertEquals("pong", called.getJSONArray("content").getJSONObject(0).getString("text"))
        }
    }

    @Test
    fun requestTimesOutAndClosesClient() {
        val process = FakeMcpProcess { request ->
            Thread.sleep(2_000)
            JSONObject()
        }
        val client = McpStdioClient(
            process = process,
            clientName = "Eta2Test",
            clientVersion = "1",
            requestTimeoutMillis = 200,
        )
        try {
            client.initialize()
            fail("expected timeout")
        } catch (error: McpStdioException) {
            assertEquals("MCP_STDIO_TIMEOUT", error.code)
            assertTrue(error.message.orEmpty().isNotBlank())
        } finally {
            client.close()
        }
    }

    /** 用管道模拟一个只说 JSON-RPC 的子进程。 */
    private class FakeMcpProcess(
        private val responder: (JSONObject) -> JSONObject,
    ) : Process() {
        private val clientToServer = PipedOutputStream()
        private val serverInput = PipedInputStream(clientToServer)
        private val serverToClient = PipedOutputStream()
        private val clientInput = PipedInputStream(serverToClient)

        private val serverThread = Thread {
            runCatching {
                BufferedReader(InputStreamReader(serverInput, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { line ->
                        val request = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
                        val response = JSONObject()
                            .put("jsonrpc", "2.0")
                            .put("id", request.opt("id"))
                            .put("result", responder(request))
                        synchronized(serverToClient) {
                            serverToClient.write(response.toString().toByteArray(Charsets.UTF_8))
                            serverToClient.write('\n'.code)
                            serverToClient.flush()
                        }
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        override fun getOutputStream() = clientToServer

        override fun getInputStream() = clientInput

        override fun getErrorStream() = ByteArrayInputStream(ByteArray(0))

        override fun waitFor(): Int {
            serverThread.join()
            return 0
        }

        override fun exitValue(): Int =
            if (serverThread.isAlive) throw IllegalThreadStateException() else 0

        override fun destroy() {
            runCatching { serverInput.close() }
            runCatching { serverToClient.close() }
        }
    }
}
