package io.github.mangi.eta.agent.mcp.artex

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtexRuntimeManagerTest {
    @Test
    fun artexDashboardAndTrafficProxyBindOnlyToLoopback() {
        val command = ArtexRuntimeManager.buildArtexStartCommand(webPort = 8787, proxyPort = 8788)

        assertTrue(command.contains("-addr '127.0.0.1:8787'"))
        assertTrue(command.contains("-proxy '127.0.0.1:8788'"))
        assertTrue(command.contains("/opt/eta-artex/runtime/bin/start.sh"))
        assertTrue(command.contains("ARTEX_CONFIG="))
        assertFalse(command.contains("0.0.0.0"))
    }

    @Test
    fun postgresProcessUsesPrivateDataSocketAndLoopbackListener() {
        val command = ArtexRuntimeManager.buildPostgresStartCommand(
            postgresBinDirectory = "/usr/lib/postgresql/17/bin",
            dataDirectory = "/opt/eta-artex/postgres/data",
            socketDirectory = "/opt/eta-artex/postgres/socket",
            port = 5433,
        )

        assertTrue(command.contains("runuser -u postgres"))
        assertTrue(command.contains("-D '/opt/eta-artex/postgres/data'"))
        assertTrue(command.contains("-c listen_addresses='127.0.0.1'"))
        assertTrue(command.contains("-c port=5433"))
        assertTrue(command.contains("-c unix_socket_directories='/opt/eta-artex/postgres/socket'"))
    }
}
