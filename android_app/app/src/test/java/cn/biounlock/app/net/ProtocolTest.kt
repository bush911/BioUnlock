package cn.biounlock.app.net

import cn.biounlock.app.data.AppLanguage
import cn.biounlock.app.data.ThemeColor
import cn.biounlock.app.data.ThemeMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    @Test
    fun signedPayloadMatchesPcFormat() {
        val bytes = LanProtocol.buildSignedPayload("cid-123", "abc==", "unlock")
        assertEquals("cid-123:abc==:unlock", String(bytes, Charsets.UTF_8))
    }

    @Test
    fun parsesDiscoveryPacketAndFallsBackToSourceIp() {
        val raw = """
            {
              "type": "BIOUNLOCK_PC_V1",
              "pcId": "pc-1",
              "pcName": "Desktop",
              "port": 47891,
              "ip": "",
              "pairingActive": true
            }
        """.trimIndent()
        val pc = LanProtocol.parseDiscoveryPacket(raw, "192.168.71.52")
        assertNotNull(pc)
        assertEquals("192.168.71.52", pc!!.ip)
        assertEquals(47891, pc.port)
        assertTrue(pc.pairingActive)

        assertNull(LanProtocol.parseDiscoveryPacket("""{"type":"OTHER"}""", "1.2.3.4"))
    }

    @Test
    fun parsesStatusJson() {
        val st = LanProtocol.parseStatusJson(
            """{"pcId":"p1","pcName":"MyPC","locked":true,"cpInstalled":false,"hasPassword":true}"""
        )
        assertEquals("MyPC", st.pcName)
        assertTrue(st.locked)
        assertFalse(st.cpInstalled)
        assertTrue(st.hasPassword)
    }

    @Test
    fun themeAndLanguageEnumsFallbackCleanly() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("unknown"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("light"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("dark"))

        assertEquals(ThemeColor.EMERALD, ThemeColor.fromKey(null))
        assertEquals(ThemeColor.EMERALD, ThemeColor.fromKey("invalid"))
        assertEquals(ThemeColor.BLUE, ThemeColor.fromKey("blue"))
        assertEquals(ThemeColor.DYNAMIC, ThemeColor.fromKey("dynamic"))

        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromKey(null))
        assertEquals(AppLanguage.ZH, AppLanguage.fromKey("zh"))
        assertEquals(AppLanguage.EN, AppLanguage.fromKey("en"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromKey("invalid"))
    }

    @Test
    fun resolvesAllPcServerCodes() {
        assertEquals(ServerMessageKey.UNLOCK_SUCCESS, LanProtocol.resolveServerCode("0x00000000"))
        assertEquals(ServerMessageKey.LOCK_SUCCESS, LanProtocol.resolveServerCode("LOCK_OK"))
        assertEquals(ServerMessageKey.LOCK_SYSTEM_FAILED, LanProtocol.resolveServerCode("LOCK_FAILED"))
        assertEquals(ServerMessageKey.NTSTATUS_LOGON_FAILURE, LanProtocol.resolveServerCode("0xc000006d"))
        assertEquals(ServerMessageKey.NTSTATUS_WRONG_PASSWORD, LanProtocol.resolveServerCode("0xC000006A"))
        assertEquals(ServerMessageKey.NTSTATUS_NO_SUCH_USER, LanProtocol.resolveServerCode("0xC0000064"))
        assertEquals(ServerMessageKey.NTSTATUS_ACCOUNT_DISABLED, LanProtocol.resolveServerCode("0xC0000072"))
        assertEquals(ServerMessageKey.NTSTATUS_ACCOUNT_LOCKED_OUT, LanProtocol.resolveServerCode("0xC0000234"))
        assertEquals(ServerMessageKey.NTSTATUS_INVALID_PARAMETER, LanProtocol.resolveServerCode("0xC000000D"))
        assertEquals(ServerMessageKey.NTSTATUS_OTHER, LanProtocol.resolveServerCode("0xC0000099"))

        assertEquals(ServerMessageKey.UNKNOWN_DEVICE, LanProtocol.resolveServerCode("UNKNOWN_DEVICE"))
        assertEquals(ServerMessageKey.NO_PASSWORD, LanProtocol.resolveServerCode("NO_PASSWORD"))
        assertEquals(ServerMessageKey.NOT_LOCKED, LanProtocol.resolveServerCode("NOT_LOCKED"))
        assertEquals(ServerMessageKey.PIPE_WRITE_FAILED, LanProtocol.resolveServerCode("PIPE_WRITE_FAILED"))
        assertEquals(ServerMessageKey.UNLOCK_TIMEOUT, LanProtocol.resolveServerCode("TIMEOUT"))
        assertEquals(ServerMessageKey.INVALID_PAIRING_CODE, LanProtocol.resolveServerCode("INVALID_PAIRING_CODE"))
        assertEquals(ServerMessageKey.INVALID_CHALLENGE, LanProtocol.resolveServerCode("INVALID_CHALLENGE"))
        assertEquals(ServerMessageKey.BAD_SIGNATURE, LanProtocol.resolveServerCode("BAD_SIGNATURE"))
        assertEquals(ServerMessageKey.DPAPI_ERROR, LanProtocol.resolveServerCode("DPAPI_ERROR"))
        assertEquals(ServerMessageKey.MISSING_FIELDS, LanProtocol.resolveServerCode("MISSING_FIELDS"))
        assertEquals(ServerMessageKey.INVALID_KEY, LanProtocol.resolveServerCode("INVALID_KEY"))
        assertEquals(ServerMessageKey.BAD_ACTION, LanProtocol.resolveServerCode("BAD_ACTION"))
        assertEquals(ServerMessageKey.BAD_JSON, LanProtocol.resolveServerCode("BAD_JSON"))
        assertEquals(ServerMessageKey.NOT_FOUND, LanProtocol.resolveServerCode("NOT_FOUND"))

        assertNull(LanProtocol.resolveServerCode(null))
        assertNull(LanProtocol.resolveServerCode(""))
        assertNull(LanProtocol.resolveServerCode("HTTP_500"))
    }

    @Test
    fun extractsCodeBeforeErrorFallback() {
        assertEquals(
            "0xC000006D",
            LanProtocol.extractCode(JSONObject("""{"code":"0xC000006D","error":"IGNORED"}"""), "DEF"),
        )
        assertEquals(
            "INVALID_CHALLENGE",
            LanProtocol.extractCode(JSONObject("""{"code":"","error":"INVALID_CHALLENGE"}"""), "DEF"),
        )
        assertEquals(
            "DEF",
            LanProtocol.extractCode(JSONObject("""{}"""), "DEF"),
        )
    }
}
