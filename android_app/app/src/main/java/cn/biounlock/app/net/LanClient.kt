package cn.biounlock.app.net

import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL

enum class LanErrorKind {
    TIMEOUT,
    UNREACHABLE,
    UNKNOWN_DEVICE,
    SERVER_ERROR,
}

enum class ServerMessageKey {
    UNLOCK_SUCCESS,
    LOCK_SUCCESS,
    LOCK_SYSTEM_FAILED,
    UNKNOWN_DEVICE,
    NO_PASSWORD,
    NOT_LOCKED,
    PIPE_WRITE_FAILED,
    UNLOCK_TIMEOUT,
    NTSTATUS_LOGON_FAILURE,
    NTSTATUS_WRONG_PASSWORD,
    NTSTATUS_NO_SUCH_USER,
    NTSTATUS_ACCOUNT_DISABLED,
    NTSTATUS_ACCOUNT_LOCKED_OUT,
    NTSTATUS_INVALID_PARAMETER,
    NTSTATUS_OTHER,
    BAD_JSON,
    MISSING_FIELDS,
    INVALID_KEY,
    INVALID_PAIRING_CODE,
    BAD_ACTION,
    INVALID_CHALLENGE,
    BAD_SIGNATURE,
    DPAPI_ERROR,
    NOT_FOUND,
}

class LanException(
    val kind: LanErrorKind,
    val serverMessage: String? = null,
    val errorCode: String? = null,
    cause: Throwable? = null,
) : Exception(serverMessage ?: errorCode ?: kind.name, cause)

data class DiscoveredPc(
    val pcId: String,
    val pcName: String,
    val ip: String,
    val port: Int,
    val pairingActive: Boolean,
)

data class PcStatus(
    val pcId: String,
    val pcName: String,
    val locked: Boolean,
    val cpInstalled: Boolean,
    val hasPassword: Boolean,
)

data class ChallengeResponse(
    val challengeId: String,
    val nonceB64: String,
    val ttlSeconds: Int,
)

data class ActionResult(
    val ok: Boolean,
    val code: String,
    val message: String,
)

data class PairResult(
    val ok: Boolean,
    val pcId: String,
    val pcName: String,
    val message: String,
)

object LanProtocol {
    const val DISCOVERY_PORT = 47892
    const val DISCOVERY_MAGIC = "BIOUNLOCK_DISCOVER_V1"
    private val HEX_NTSTATUS_REGEX = Regex("^0X[0-9A-F]{8}$")

    fun buildSignedPayload(challengeId: String, nonceB64: String, action: String): ByteArray =
        "$challengeId:$nonceB64:$action".toByteArray(Charsets.UTF_8)

    fun extractCode(obj: JSONObject, defaultCode: String): String =
        obj.optString("code").trim()
            .ifEmpty { obj.optString("error").trim() }
            .ifEmpty { defaultCode }

    fun resolveServerCode(rawCode: String?): ServerMessageKey? {
        val normalized = rawCode?.trim()?.uppercase()?.ifEmpty { null } ?: return null
        return when (normalized) {
            "0X00000000" -> ServerMessageKey.UNLOCK_SUCCESS
            "LOCK_OK" -> ServerMessageKey.LOCK_SUCCESS
            "LOCK_FAILED" -> ServerMessageKey.LOCK_SYSTEM_FAILED
            "UNKNOWN_DEVICE" -> ServerMessageKey.UNKNOWN_DEVICE
            "NO_PASSWORD" -> ServerMessageKey.NO_PASSWORD
            "NOT_LOCKED" -> ServerMessageKey.NOT_LOCKED
            "PIPE_WRITE_FAILED" -> ServerMessageKey.PIPE_WRITE_FAILED
            "TIMEOUT" -> ServerMessageKey.UNLOCK_TIMEOUT
            "0XC000006D" -> ServerMessageKey.NTSTATUS_LOGON_FAILURE
            "0XC000006A" -> ServerMessageKey.NTSTATUS_WRONG_PASSWORD
            "0XC0000064" -> ServerMessageKey.NTSTATUS_NO_SUCH_USER
            "0XC0000072" -> ServerMessageKey.NTSTATUS_ACCOUNT_DISABLED
            "0XC0000234" -> ServerMessageKey.NTSTATUS_ACCOUNT_LOCKED_OUT
            "0XC000000D" -> ServerMessageKey.NTSTATUS_INVALID_PARAMETER
            "BAD_JSON" -> ServerMessageKey.BAD_JSON
            "MISSING_FIELDS" -> ServerMessageKey.MISSING_FIELDS
            "INVALID_KEY" -> ServerMessageKey.INVALID_KEY
            "INVALID_PAIRING_CODE" -> ServerMessageKey.INVALID_PAIRING_CODE
            "BAD_ACTION" -> ServerMessageKey.BAD_ACTION
            "INVALID_CHALLENGE" -> ServerMessageKey.INVALID_CHALLENGE
            "BAD_SIGNATURE" -> ServerMessageKey.BAD_SIGNATURE
            "DPAPI_ERROR" -> ServerMessageKey.DPAPI_ERROR
            "NOT_FOUND" -> ServerMessageKey.NOT_FOUND
            else -> if (HEX_NTSTATUS_REGEX.matches(normalized)) ServerMessageKey.NTSTATUS_OTHER else null
        }
    }

    fun parseDiscoveryPacket(raw: String, sourceIp: String): DiscoveredPc? {
        return try {
            val obj = JSONObject(raw)
            if (obj.optString("type") != "BIOUNLOCK_PC_V1") return null
            val ip = obj.optString("ip").ifBlank { sourceIp }
            DiscoveredPc(
                pcId = obj.optString("pcId"),
                pcName = obj.optString("pcName", "Windows PC"),
                ip = ip,
                port = obj.optInt("port", 47891),
                pairingActive = obj.optBoolean("pairingActive", false),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseStatusJson(raw: String): PcStatus {
        val obj = JSONObject(raw)
        return PcStatus(
            pcId = obj.optString("pcId"),
            pcName = obj.optString("pcName", "Windows PC"),
            locked = obj.optBoolean("locked", false),
            cpInstalled = obj.optBoolean("cpInstalled", false),
            hasPassword = obj.optBoolean("hasPassword", false),
        )
    }
}

class LanClient {

    fun discoverPcs(timeoutMs: Int = 1400): List<DiscoveredPc> {
        val found = LinkedHashMap<String, DiscoveredPc>()
        val targets = linkedSetOf("255.255.255.255")

        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    val bcast = ia.broadcast ?: continue
                    val hostAddr = bcast.hostAddress ?: continue
                    if (!hostAddr.contains(":")) {
                        targets.add(hostAddr)
                    }
                }
            }
        } catch (_: Exception) {
        }

        val socket = DatagramSocket()
        try {
            socket.broadcast = true
            socket.soTimeout = 300
            val msg = LanProtocol.DISCOVERY_MAGIC.toByteArray(Charsets.UTF_8)
            for (target in targets) {
                try {
                    val pkt = DatagramPacket(msg, msg.size, InetAddress.getByName(target), LanProtocol.DISCOVERY_PORT)
                    socket.send(pkt)
                } catch (_: Exception) {
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                    val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val srcIp = packet.address?.hostAddress ?: ""
                    val pc = LanProtocol.parseDiscoveryPacket(raw, srcIp)
                    if (pc != null && pc.pcId.isNotBlank() && pc.ip.isNotBlank()) {
                        found[pc.pcId] = pc
                    }
                } catch (_: SocketTimeoutException) {
                    // Continue waiting until deadline
                }
            }
        } finally {
            socket.close()
        }
        return found.values.toList()
    }

    fun getStatus(host: String, port: Int, deviceId: String): Result<PcStatus> = runLanCatching {
        val (code, body) = httpGet("http://$host:$port/api/status?deviceId=$deviceId")
        val obj = JSONObject(body)
        if (code !in 200..299) {
            val errCode = LanProtocol.extractCode(obj, "HTTP_$code")
            val msg = obj.optString("message").ifBlank { null }
            if (code == 403 && errCode == "UNKNOWN_DEVICE") {
                throw LanException(LanErrorKind.UNKNOWN_DEVICE, msg, errCode)
            }
            throw LanException(LanErrorKind.SERVER_ERROR, msg, errCode)
        }
        LanProtocol.parseStatusJson(body)
    }

    fun pair(
        host: String,
        port: Int,
        pairingCode: String,
        deviceId: String,
        deviceName: String,
        unlockPublicKeyB64: String,
        lockPublicKeyB64: String,
    ): Result<PairResult> = runLanCatching {
        val req = JSONObject()
            .put("pairingCode", pairingCode)
            .put("deviceId", deviceId)
            .put("deviceName", deviceName)
            .put("unlockPublicKeyB64", unlockPublicKeyB64)
            .put("lockPublicKeyB64", lockPublicKeyB64)
        val (code, body) = httpPost("http://$host:$port/api/pair", req.toString())
        val obj = JSONObject(body)
        if (code !in 200..299 || !obj.optBoolean("ok", false)) {
            val errCode = LanProtocol.extractCode(obj, "HTTP_$code")
            val msg = obj.optString("message").ifBlank { null }
            throw LanException(LanErrorKind.SERVER_ERROR, msg, errCode)
        }
        PairResult(
            ok = true,
            pcId = obj.getString("pcId"),
            pcName = obj.optString("pcName", "Windows PC"),
            message = "",
        )
    }

    fun requestChallenge(host: String, port: Int, deviceId: String, action: String): Result<ChallengeResponse> = runLanCatching {
        val req = JSONObject()
            .put("deviceId", deviceId)
            .put("action", action)
        val (code, body) = httpPost("http://$host:$port/api/challenge", req.toString())
        val obj = JSONObject(body)
        if (code !in 200..299) {
            val errCode = LanProtocol.extractCode(obj, "HTTP_$code")
            val msg = obj.optString("message").ifBlank { null }
            val kind = if (code == 403 && errCode == "UNKNOWN_DEVICE") LanErrorKind.UNKNOWN_DEVICE else LanErrorKind.SERVER_ERROR
            throw LanException(kind, msg, errCode)
        }
        ChallengeResponse(
            challengeId = obj.getString("challengeId"),
            nonceB64 = obj.getString("nonceB64"),
            ttlSeconds = obj.optInt("ttlSeconds", 15),
        )
    }

    fun submitUnlock(
        host: String,
        port: Int,
        deviceId: String,
        challengeId: String,
        signatureB64: String,
    ): Result<ActionResult> = runLanCatching {
        val req = JSONObject()
            .put("deviceId", deviceId)
            .put("challengeId", challengeId)
            .put("signatureB64", signatureB64)
        val (code, body) = httpPost("http://$host:$port/api/unlock", req.toString())
        val obj = JSONObject(body)
        val ok = code in 200..299 && obj.optBoolean("ok", false)
        ActionResult(
            ok = ok,
            code = LanProtocol.extractCode(obj, if (ok) "0x00000000" else "HTTP_$code"),
            message = obj.optString("message").ifBlank { "HTTP $code" },
        )
    }

    fun submitLock(
        host: String,
        port: Int,
        deviceId: String,
        challengeId: String,
        signatureB64: String,
    ): Result<ActionResult> = runLanCatching {
        val req = JSONObject()
            .put("deviceId", deviceId)
            .put("challengeId", challengeId)
            .put("signatureB64", signatureB64)
        val (code, body) = httpPost("http://$host:$port/api/lock", req.toString())
        val obj = JSONObject(body)
        val ok = code in 200..299 && obj.optBoolean("ok", false)
        ActionResult(
            ok = ok,
            code = LanProtocol.extractCode(obj, if (ok) "LOCK_OK" else "LOCK_FAILED"),
            message = obj.optString("message").ifBlank { "HTTP $code" },
        )
    }

    private inline fun <T> runLanCatching(block: () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: LanException) {
            Result.failure(e)
        } catch (e: SocketTimeoutException) {
            Result.failure(LanException(LanErrorKind.TIMEOUT, cause = e))
        } catch (e: IOException) {
            Result.failure(LanException(LanErrorKind.UNREACHABLE, cause = e))
        } catch (e: Throwable) {
            Result.failure(LanException(LanErrorKind.SERVER_ERROR, serverMessage = e.message, errorCode = null, cause = e))
        }
    }

    private fun httpGet(urlStr: String): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 1500
            readTimeout = 3000
        }
        return readResponse(conn)
    }

    private fun httpPost(urlStr: String, jsonBody: String): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 2000
            readTimeout = 8500
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(jsonBody)
            writer.flush()
        }
        return readResponse(conn)
    }

    private fun readResponse(conn: HttpURLConnection): Pair<Int, String> {
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                "{}"
            }
            code to text
        } finally {
            conn.disconnect()
        }
    }
}
