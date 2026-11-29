package com.omvcompanion.app.data.rpc

import com.omvcompanion.app.security.LocalNetworkAccess
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.fail
import org.junit.Test
import java.net.ServerSocket

class LocalNetworkBlockedTest {

    /** A local port with nothing listening, so the connection is refused immediately. */
    private fun closedPortUrl(): String {
        val port = ServerSocket(0).use { it.localPort }
        return "http://127.0.0.1:$port"
    }

    private suspend fun loginError(blocked: Boolean): String {
        val client = OmvRpcClient(listOf(closedPortUrl()), "admin", "secret", allowInsecureHttp = true, localNetworkBlocked = { blocked })
        try {
            client.login()
            fail("Expected a connection failure")
        } catch (e: OmvConnectionException) {
            return e.message.orEmpty()
        }
        error("unreachable")
    }

    @Test fun `blocked local network explains the Android permission instead of a generic error`() = runTest {
        assertEquals(LocalNetworkAccess.BLOCKED_MESSAGE, loginError(blocked = true))
    }

    @Test fun `allowed local network keeps the normal connection error`() = runTest {
        assertNotEquals(LocalNetworkAccess.BLOCKED_MESSAGE, loginError(blocked = false))
    }
}
