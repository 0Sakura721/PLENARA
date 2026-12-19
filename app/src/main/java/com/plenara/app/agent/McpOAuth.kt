package com.plenara.app.agent

import com.plenara.app.data.KeystoreCrypto
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * OAuth 2.1 authorization state for one [McpServerConfig], following the
 * MCP Authorization specification: protected-resource metadata discovery
 * (RFC 9728), authorization-server metadata (RFC 8414, with OpenID Connect
 * discovery as fallback), dynamic client registration (RFC 7591) when the
 * authorization server offers it, authorization-code flow with PKCE S256,
 * and the RFC 8707 `resource` parameter on both the authorization request
 * and every token request.
 *
 * [encryptedAccessToken], [encryptedRefreshToken] and
 * [pendingEncryptedVerifier] are [KeystoreCrypto] ciphertext, decrypted
 * only on the IO thread at use time; plaintext tokens and verifiers never
 * reach logs, error messages or exports ([McpServers.toJson] omits the
 * whole oauth object when header values are excluded). The pending fields
 * hold one in-flight browser authorization: the random `state` value and
 * the encrypted PKCE verifier, valid for ten minutes.
 */
data class McpOAuthState(
    val clientId: String = "",
    val issuer: String = "",
    val authorizationEndpoint: String = "",
    val tokenEndpoint: String = "",
    val resource: String = "",
    val scope: String = "",
    val encryptedAccessToken: String = "",
    val encryptedRefreshToken: String = "",
    val expiresAtMs: Long = 0,
    val pendingState: String = "",
    val pendingEncryptedVerifier: String = "",
    val pendingStartedAtMs: Long = 0,
)

enum class McpOAuthStatus { NONE, PENDING, AUTHORIZED, EXPIRED }

/**
 * Display / decision status of an authorization state. A decryptable
 * access token is not required here: ciphertext presence plus expiry
 * decides, decryption failure surfaces at request time. An
 * [McpOAuthState.expiresAtMs] of 0 means the server issued no expiry, so
 * the token counts as not expired. A pending authorization older than
 * ten minutes no longer counts as pending.
 */
fun McpOAuthState?.status(
    nowMs: Long = System.currentTimeMillis(),
): McpOAuthStatus {
    if (this == null) return McpOAuthStatus.NONE
    val hasAccess = encryptedAccessToken.isNotEmpty()
    val hasRefresh = encryptedRefreshToken.isNotEmpty()
    if (hasAccess && (expiresAtMs <= 0L || expiresAtMs > nowMs)) {
        return McpOAuthStatus.AUTHORIZED
    }
    if (hasAccess || hasRefresh) return McpOAuthStatus.EXPIRED
    if (pendingState.isNotEmpty() && pendingEncryptedVerifier.isNotEmpty() &&
        pendingStartedAtMs > 0L &&
        nowMs - pendingStartedAtMs <= McpOAuth.PENDING_TTL_MS
    ) {
        return McpOAuthStatus.PENDING
    }
    return McpOAuthStatus.NONE
}

/**
 * Browser authorization flow for MCP servers. Every operation runs on
 * Dispatchers.IO, returns [Result] and never throws except
 * [CancellationException]; failures carry a Chinese message fit for the
 * settings UI.
 *
 * Security posture mirrors [McpClient]: unless the server opted in to
 * intranet targets, every discovered endpoint (protected-resource and
 * authorization-server metadata, registration, token and the browser
 * authorization endpoint) must be https, pass the [McpSsrf] hostname and
 * resolved-address checks, and connect through the validating DNS.
 * Discovery GETs follow at most three redirects with per-hop validation;
 * credential-bearing POSTs (registration, token) never follow redirects.
 * Response bodies are size-capped.
 */
object McpOAuth {

    const val REDIRECT_URI = "plenara://mcp-oauth"

    internal const val PENDING_TTL_MS = 10L * 60L * 1000L

    private const val CLIENT_NAME = "PLENARA"
    private const val USER_AGENT = "PLENARA/0.11.4"
    private const val MAX_REDIRECTS = 3
    private const val MAX_BODY_BYTES = 256 * 1024
    private const val CONNECT_TIMEOUT_SECONDS = 10L
    private const val READ_TIMEOUT_SECONDS = 20L
    private const val CALL_TIMEOUT_SECONDS = 30L
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private val secureRandom = SecureRandom()

    /**
     * Discovers the authorization server for [config], registers a
     * public client dynamically when needed, and returns the config
     * carrying the pending authorization together with the authorization
     * URL to open in the browser. The caller must persist the returned
     * config before opening the URL so the pending state and encrypted
     * PKCE verifier survive process death during the browser round trip.
     * Existing tokens are kept while re-authorizing against the same
     * issuer, so cancelling in the browser does not lose a working
     * authorization.
     */
    suspend fun startAuthorization(
        config: McpServerConfig,
    ): Result<Pair<McpServerConfig, String>> {
        val job = currentCoroutineContext()[Job]
        return try {
            withContext(Dispatchers.IO) {
                Result.success(startAuthorizationBlocking(config, job))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: McpException) {
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(
                McpException("开始浏览器授权失败：${e.message ?: "未知错误"}"),
            )
        }
    }

    /**
     * Completes a pending authorization with the `code` and `state`
     * delivered to [REDIRECT_URI]: validates state and the ten-minute
     * pending window, exchanges the code at the token endpoint and
     * returns the config with encrypted tokens and the pending fields
     * cleared.
     */
    suspend fun completeAuthorization(
        config: McpServerConfig,
        code: String,
        state: String,
    ): Result<McpServerConfig> {
        val job = currentCoroutineContext()[Job]
        return try {
            withContext(Dispatchers.IO) {
                Result.success(completeAuthorizationBlocking(config, code, state, job))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: McpException) {
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(
                McpException("完成浏览器授权失败：${e.message ?: "未知错误"}"),
            )
        }
    }

    /**
     * Returns [config] unchanged when it has no OAuth state, no tokens
     * yet, or an access token that has not expired. An expired (or
     * missing) access token with a refresh token is refreshed and the
     * updated config returned; any refresh failure asks the user to
     * authorize again in the browser.
     */
    suspend fun refreshIfNeeded(
        config: McpServerConfig,
    ): Result<McpServerConfig> {
        val oauth = config.oauth ?: return Result.success(config)
        if (oauth.encryptedAccessToken.isEmpty() &&
            oauth.encryptedRefreshToken.isEmpty()
        ) {
            return Result.success(config)
        }
        if (oauth.status() == McpOAuthStatus.AUTHORIZED) {
            return Result.success(config)
        }
        val job = currentCoroutineContext()[Job]
        return try {
            withContext(Dispatchers.IO) {
                Result.success(refreshBlocking(config, oauth, job))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: McpException) {
            Result.failure(e)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(
                McpException("刷新浏览器授权失败，请重新授权"),
            )
        }
    }

    /**
     * Removes the authorization (tokens, expiry, scope and any pending
     * flow) while keeping the client registration and discovered
     * endpoints, so authorizing again does not register a fresh client
     * every time. Status afterwards is [McpOAuthStatus.NONE].
     */
    fun clearAuthorization(config: McpServerConfig): McpServerConfig {
        val oauth = config.oauth ?: return config
        return config.copy(
            oauth = oauth.copy(
                scope = "",
                encryptedAccessToken = "",
                encryptedRefreshToken = "",
                expiresAtMs = 0,
                pendingState = "",
                pendingEncryptedVerifier = "",
                pendingStartedAtMs = 0,
            ),
        )
    }

    // ------------------------------------------------------------ start

    private fun startAuthorizationBlocking(
        config: McpServerConfig,
        job: Job?,
    ): Pair<McpServerConfig, String> {
        val serverUrl = config.url.trim().toHttpUrlOrNull()
            ?.newBuilder()?.fragment(null)?.build()
            ?: throw McpException(
                "MCP 服务器地址格式不正确，无法开始浏览器授权",
            )
        validateEndpoint(serverUrl, config.allowIntranet, "MCP 服务器地址")
            ?.let { throw McpException(it) }
        val http = OAuthHttp(config.allowIntranet, job)
        val resourceMeta = discoverProtectedResource(http, serverUrl, config)
        val issuerUrl = resourceMeta.authorizationServer
            .toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build()
            ?: throw McpException(
                "该 MCP 服务器声明的授权服务器地址不正确，无法使用浏览器授权；" +
                    "可改用手动填写 Authorization 令牌",
            )
        validateEndpoint(issuerUrl, config.allowIntranet, "授权服务器地址")
            ?.let { throw McpException(it) }
        val asMeta = discoverAuthorizationServer(http, issuerUrl, config)
        val authorizationUrl = asMeta.authorizationEndpoint.toHttpUrlOrNull()
            ?: throw McpException("授权服务器返回的授权端点地址不正确")
        validateEndpoint(
            authorizationUrl, config.allowIntranet, "授权端点",
            checkHost = true,
        )?.let { throw McpException(it) }
        val tokenUrl = asMeta.tokenEndpoint.toHttpUrlOrNull()
            ?: throw McpException("授权服务器返回的令牌端点地址不正确")
        validateEndpoint(tokenUrl, config.allowIntranet, "令牌端点")
            ?.let { throw McpException(it) }

        val issuer = asMeta.issuer.ifBlank { issuerUrl.toString() }
        val existing = config.oauth
        // Registration and tokens carry over only for the same issuer
        // (a blank stored issuer is treated as the same server).
        val kept = existing?.takeIf {
            it.issuer.isBlank() ||
                it.issuer.trimEnd('/') == issuer.trimEnd('/')
        }
        var clientId = kept?.clientId ?: ""
        if (clientId.isBlank()) {
            val registrationEndpoint = asMeta.registrationEndpoint
            if (registrationEndpoint.isBlank()) {
                throw McpException(
                    "该 MCP 服务器的授权服务不支持动态客户端注册，" +
                        "且尚无已注册的 client_id，无法使用浏览器授权；" +
                        "请改用手动填写 Authorization 令牌",
                )
            }
            val registrationUrl = registrationEndpoint.toHttpUrlOrNull()
                ?: throw McpException("授权服务器返回的注册端点地址不正确")
            validateEndpoint(registrationUrl, config.allowIntranet, "注册端点")
                ?.let { throw McpException(it) }
            clientId = registerClient(
                http, registrationUrl,
                resourceMeta.scopes.joinToString(" "),
            )
        }

        val verifier = randomToken()
        val challenge = base64Url(
            MessageDigest.getInstance("SHA-256")
                .digest(verifier.toByteArray(Charsets.US_ASCII)),
        )
        val state = randomToken()
        val encryptedVerifier = try {
            KeystoreCrypto.encrypt(verifier)
        } catch (e: Exception) {
            throw McpException("无法安全保存授权校验信息，请重试")
        }
        val resource = resourceMeta.resource.ifBlank { serverUrl.toString() }
        val scope = resourceMeta.scopes.joinToString(" ")
        val newState = McpOAuthState(
            clientId = clientId,
            issuer = issuer,
            authorizationEndpoint = asMeta.authorizationEndpoint,
            tokenEndpoint = asMeta.tokenEndpoint,
            resource = resource,
            scope = scope.ifBlank { kept?.scope ?: "" },
            encryptedAccessToken = kept?.encryptedAccessToken ?: "",
            encryptedRefreshToken = kept?.encryptedRefreshToken ?: "",
            expiresAtMs = kept?.expiresAtMs ?: 0,
            pendingState = state,
            pendingEncryptedVerifier = encryptedVerifier,
            pendingStartedAtMs = System.currentTimeMillis(),
        )
        val authorizationRequest = authorizationUrl.newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("state", state)
            .addQueryParameter("resource", resource)
            .apply {
                if (scope.isNotBlank()) addQueryParameter("scope", scope)
            }
            .build()
        return config.copy(oauth = newState) to authorizationRequest.toString()
    }

    private data class ProtectedResourceMeta(
        val resource: String,
        val authorizationServer: String,
        val scopes: List<String>,
    )

    /**
     * RFC 9728 discovery: the path-inserted well-known URI first
     * (origin + "/.well-known/oauth-protected-resource" + server path),
     * then the origin root document. A document whose declared resource
     * lives on a different origin than the server is not trusted.
     */
    private fun discoverProtectedResource(
        http: OAuthHttp,
        serverUrl: HttpUrl,
        config: McpServerConfig,
    ): ProtectedResourceMeta {
        val candidates = mutableListOf<HttpUrl>()
        val path = serverUrl.encodedPath
        if (path != "/" && path.isNotEmpty()) {
            candidates.add(
                wellKnownUrl(
                    serverUrl,
                    "/.well-known/oauth-protected-resource" + path,
                ),
            )
        }
        candidates.add(
            wellKnownUrl(serverUrl, "/.well-known/oauth-protected-resource"),
        )
        for (candidate in candidates.distinct()) {
            val json = http.getJson(candidate) ?: continue
            val servers = optStringList(json, "authorization_servers")
            val first = servers.firstOrNull { it.isNotBlank() } ?: continue
            val resource = optCleanString(json, "resource")
            if (resource.isNotBlank()) {
                val resourceUrl = resource.toHttpUrlOrNull()
                if (resourceUrl == null ||
                    resourceUrl.scheme != serverUrl.scheme ||
                    resourceUrl.host != serverUrl.host ||
                    resourceUrl.port != serverUrl.port
                ) {
                    continue
                }
            }
            return ProtectedResourceMeta(
                resource = resource,
                authorizationServer = first.trim(),
                scopes = optStringList(json, "scopes_supported")
                    .map { it.trim() }.filter { it.isNotEmpty() },
            )
        }
        throw McpException(
            "该 MCP 服务器「${config.name}」未提供 OAuth 受保护资源元数据，" +
                "无法使用浏览器授权；可改用手动填写 Authorization 令牌",
        )
    }

    private data class AuthorizationServerMeta(
        val issuer: String,
        val authorizationEndpoint: String,
        val tokenEndpoint: String,
        val registrationEndpoint: String,
    )

    /**
     * RFC 8414 discovery with the well-known segment inserted before the
     * issuer path, then the OpenID Connect variants (inserted and
     * appended). Documents whose declared issuer does not match the
     * discovered issuer, or that rule out the authorization-code grant
     * or PKCE S256, are rejected.
     */
    private fun discoverAuthorizationServer(
        http: OAuthHttp,
        issuerUrl: HttpUrl,
        config: McpServerConfig,
    ): AuthorizationServerMeta {
        val path = issuerUrl.encodedPath.trimEnd('/')
        val candidates = mutableListOf(
            wellKnownUrl(
                issuerUrl,
                "/.well-known/oauth-authorization-server" + path,
            ),
            wellKnownUrl(
                issuerUrl,
                "/.well-known/openid-configuration" + path,
            ),
        )
        if (path.isNotEmpty()) {
            candidates.add(
                wellKnownUrl(issuerUrl, path + "/.well-known/openid-configuration"),
            )
        }
        for (candidate in candidates.distinct()) {
            val json = http.getJson(candidate) ?: continue
            val declaredIssuer = optCleanString(json, "issuer")
            if (declaredIssuer.isNotBlank() &&
                declaredIssuer.trimEnd('/') != issuerUrl.toString().trimEnd('/')
            ) {
                continue
            }
            val authorizationEndpoint =
                optCleanString(json, "authorization_endpoint")
            val tokenEndpoint = optCleanString(json, "token_endpoint")
            if (authorizationEndpoint.isBlank() || tokenEndpoint.isBlank()) {
                continue
            }
            val challengeMethods =
                optStringList(json, "code_challenge_methods_supported")
            if (challengeMethods.isNotEmpty() &&
                challengeMethods.none { it.equals("S256", ignoreCase = true) }
            ) {
                throw McpException(
                    "该授权服务器不支持 PKCE S256，无法安全地使用浏览器授权；" +
                        "请改用手动填写 Authorization 令牌",
                )
            }
            val grantTypes = optStringList(json, "grant_types_supported")
            if (grantTypes.isNotEmpty() &&
                grantTypes.none { it == "authorization_code" }
            ) {
                throw McpException(
                    "该授权服务器不支持 authorization_code 授权方式，" +
                        "无法使用浏览器授权；请改用手动填写 Authorization 令牌",
                )
            }
            return AuthorizationServerMeta(
                issuer = declaredIssuer,
                authorizationEndpoint = authorizationEndpoint,
                tokenEndpoint = tokenEndpoint,
                registrationEndpoint =
                    optCleanString(json, "registration_endpoint"),
            )
        }
        throw McpException(
            "无法获取 MCP 服务器「${config.name}」的授权服务器元数据，" +
                "浏览器授权不可用；可改用手动填写 Authorization 令牌",
        )
    }

    /**
     * RFC 7591 dynamic registration of a public client. A server that
     * insists on a confidential client (a client secret with a non-none
     * token endpoint auth method) is rejected explicitly: PLENARA has
     * nowhere safe to keep a shared secret, and the returned secret is
     * never stored or logged either way.
     */
    private fun registerClient(
        http: OAuthHttp,
        registrationUrl: HttpUrl,
        scope: String,
    ): String {
        val payload = JSONObject().apply {
            put("client_name", CLIENT_NAME)
            put("application_type", "native")
            if (scope.isNotBlank()) put("scope", scope)
            put("redirect_uris", JSONArray().put(REDIRECT_URI))
            put(
                "grant_types",
                JSONArray().put("authorization_code").put("refresh_token"),
            )
            put("response_types", JSONArray().put("code"))
            put("token_endpoint_auth_method", "none")
        }.toString()
        val response = http.postJson(registrationUrl, payload, "动态客户端注册")
        val json = response.json
            ?: throw McpException(
                "动态客户端注册失败（HTTP ${response.code}）" +
                    errorCodeSuffix(response.body) +
                    "，无法使用浏览器授权；可改用手动填写 Authorization 令牌",
            )
        val authMethod = optCleanString(json, "token_endpoint_auth_method")
        if (authMethod.isNotBlank() &&
            !authMethod.equals("none", ignoreCase = true)
        ) {
            throw McpException(
                "该授权服务器要求保密客户端（$authMethod），" +
                    "暂不支持浏览器授权；请改用手动填写 Authorization 令牌",
            )
        }
        val clientId = optCleanString(json, "client_id")
        if (clientId.isBlank()) {
            throw McpException(
                "动态客户端注册未返回 client_id，无法使用浏览器授权；" +
                    "可改用手动填写 Authorization 令牌",
            )
        }
        return clientId
    }

    // ------------------------------------------------------------ complete / refresh

    private fun completeAuthorizationBlocking(
        config: McpServerConfig,
        code: String,
        state: String,
        job: Job?,
    ): McpServerConfig {
        val oauth = config.oauth
        if (oauth == null || oauth.pendingState.isEmpty() ||
            oauth.pendingEncryptedVerifier.isEmpty()
        ) {
            throw McpException("没有进行中的浏览器授权，请重新发起授权")
        }
        if (code.isBlank()) {
            throw McpException("授权回调未携带授权码，请重新发起授权")
        }
        val stateMatches = MessageDigest.isEqual(
            state.toByteArray(Charsets.UTF_8),
            oauth.pendingState.toByteArray(Charsets.UTF_8),
        )
        if (!stateMatches) {
            throw McpException("授权状态校验失败（state 不匹配），请重新发起授权")
        }
        val now = System.currentTimeMillis()
        if (oauth.pendingStartedAtMs <= 0L ||
            now - oauth.pendingStartedAtMs > PENDING_TTL_MS
        ) {
            throw McpException("浏览器授权已超时（超过 10 分钟），请重新发起授权")
        }
        if (oauth.tokenEndpoint.isBlank() || oauth.clientId.isBlank()) {
            throw McpException("授权信息不完整，请重新发起授权")
        }
        val verifier = KeystoreCrypto.decrypt(oauth.pendingEncryptedVerifier)
            ?: throw McpException("无法解密授权校验信息，请重新发起授权")
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("client_id", oauth.clientId)
            .add("code_verifier", verifier)
            .apply {
                if (oauth.resource.isNotBlank()) {
                    add("resource", oauth.resource)
                }
            }
            .build()
        val tokens = requestTokens(config, oauth, form, job, "换取令牌")
        val newState = oauth.copy(
            scope = tokens.scope.ifBlank { oauth.scope },
            encryptedAccessToken = encryptToken(tokens.accessToken),
            // A fresh grant replaces any previous refresh token: when the
            // server issues none, the old one belonged to the old grant
            // (possibly another account) and must not be kept.
            encryptedRefreshToken = tokens.refreshToken
                ?.let { encryptToken(it) } ?: "",
            expiresAtMs = tokens.expiresAtMs,
            pendingState = "",
            pendingEncryptedVerifier = "",
            pendingStartedAtMs = 0,
        )
        return config.copy(oauth = newState)
    }

    private fun refreshBlocking(
        config: McpServerConfig,
        oauth: McpOAuthState,
        job: Job?,
    ): McpServerConfig {
        if (oauth.encryptedRefreshToken.isEmpty()) {
            throw McpException("浏览器授权已过期且无刷新令牌，请重新授权")
        }
        if (oauth.tokenEndpoint.isBlank() || oauth.clientId.isBlank()) {
            throw McpException("浏览器授权信息不完整，请重新授权")
        }
        val refreshToken = KeystoreCrypto.decrypt(oauth.encryptedRefreshToken)
            ?: throw McpException("无法解密刷新令牌，请重新授权")
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", oauth.clientId)
            .apply {
                if (oauth.resource.isNotBlank()) {
                    add("resource", oauth.resource)
                }
            }
            .build()
        val tokens = try {
            requestTokens(config, oauth, form, job, "刷新令牌")
        } catch (e: McpException) {
            throw McpException("刷新浏览器授权失败，请重新授权")
        }
        val newState = oauth.copy(
            scope = tokens.scope.ifBlank { oauth.scope },
            encryptedAccessToken = encryptToken(tokens.accessToken),
            // RFC 6749: no new refresh token means the old one stays valid.
            encryptedRefreshToken = tokens.refreshToken
                ?.let { encryptToken(it) } ?: oauth.encryptedRefreshToken,
            expiresAtMs = tokens.expiresAtMs,
        )
        return config.copy(oauth = newState)
    }

    private data class TokenResponse(
        val accessToken: String,
        val refreshToken: String?,
        val expiresAtMs: Long,
        val scope: String,
    )

    private fun requestTokens(
        config: McpServerConfig,
        oauth: McpOAuthState,
        form: FormBody,
        job: Job?,
        actionLabel: String,
    ): TokenResponse {
        val tokenUrl = oauth.tokenEndpoint.toHttpUrlOrNull()
            ?: throw McpException("授权服务器的令牌端点地址不正确，请重新授权")
        validateEndpoint(tokenUrl, config.allowIntranet, "令牌端点")
            ?.let { throw McpException(it) }
        val http = OAuthHttp(config.allowIntranet, job)
        val response = http.postForm(tokenUrl, form, actionLabel)
        val json = response.json
            ?: throw McpException(
                "${actionLabel}失败（HTTP ${response.code}）" +
                    errorCodeSuffix(response.body) + "，请重新授权",
            )
        val tokenType = optCleanString(json, "token_type")
        if (tokenType.isNotBlank() &&
            !tokenType.equals("Bearer", ignoreCase = true)
        ) {
            throw McpException(
                "授权服务器返回了不支持的令牌类型（$tokenType），请重新授权",
            )
        }
        val accessToken = optCleanString(json, "access_token")
        if (accessToken.isBlank()) {
            throw McpException("${actionLabel}失败：响应未包含 access_token，请重新授权")
        }
        val expiresInSeconds = parseExpiresIn(json)
        return TokenResponse(
            accessToken = accessToken,
            refreshToken = optCleanString(json, "refresh_token")
                .takeIf { it.isNotBlank() },
            expiresAtMs = if (expiresInSeconds > 0L) {
                System.currentTimeMillis() + expiresInSeconds * 1000L
            } else {
                0L
            },
            scope = optCleanString(json, "scope"),
        )
    }

    private fun parseExpiresIn(json: JSONObject): Long {
        val numeric = json.optLong("expires_in", 0L)
        if (numeric > 0L) return numeric
        return optCleanString(json, "expires_in").toLongOrNull()
            ?.takeIf { it > 0L } ?: 0L
    }

    private fun encryptToken(plaintext: String): String = try {
        KeystoreCrypto.encrypt(plaintext)
    } catch (e: Exception) {
        throw McpException("无法安全保存授权令牌，请重新授权")
    }

    /**
     * Extracts only the machine-readable OAuth `error` code from an
     * error body for diagnostics. Descriptions and bodies are never
     * surfaced: they are server-controlled text and could reflect
     * request material back into the UI.
     */
    private fun errorCodeSuffix(body: String): String {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return ""
        val error = optCleanString(json, "error")
            .filter { it.isLetterOrDigit() || it in "_.-" }
            .take(64)
        return if (error.isEmpty()) "" else "（$error）"
    }

    // ------------------------------------------------------------ helpers

    /**
     * Endpoint policy: [McpSsrf] shape rules always; https and resolved
     * -address checks unless the server opted in to intranet targets.
     * [checkHost] additionally resolves DNS now (used for the browser
     * authorization endpoint, which this process never connects to
     * itself); endpoints we do connect to are host-checked per request
     * hop inside [OAuthHttp] and again by the validating DNS.
     */
    private fun validateEndpoint(
        url: HttpUrl,
        allowIntranet: Boolean,
        label: String,
        checkHost: Boolean = false,
    ): String? {
        McpSsrf.validateUrlShape(url, allowIntranet)?.let { return it }
        if (!allowIntranet && url.scheme != "https") {
            return "出于安全原因，$label 必须使用 https 地址" +
                "（如确需 http，请在该 MCP 服务器设置中开启「允许访问内网地址」）"
        }
        if (!allowIntranet && checkHost) {
            McpSsrf.validateHost(url)?.let { return it }
        }
        return null
    }

    private fun wellKnownUrl(base: HttpUrl, encodedPath: String): HttpUrl =
        HttpUrl.Builder()
            .scheme(base.scheme)
            .host(base.host)
            .port(base.port)
            .encodedPath(encodedPath)
            .build()

    private fun randomToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return base64Url(bytes)
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** optString that also maps a JSON null (rendered as "null") to "". */
    private fun optCleanString(json: JSONObject, key: String): String {
        if (!json.has(key) || json.isNull(key)) return ""
        return json.optString(key).trim()
            .takeIf { it != "null" } ?: ""
    }

    private fun optStringList(json: JSONObject, key: String): List<String> {
        val array = json.optJSONArray(key) ?: return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i).trim()
            if (value.isNotEmpty() && value != "null") result.add(value)
        }
        return result
    }

    private data class HttpResponse(
        val code: Int,
        val body: String,
        val json: JSONObject?,
    )

    /**
     * Minimal HTTP layer for discovery / registration / token requests.
     * Redirects are never followed by OkHttp: GET discovery follows at
     * most [MAX_REDIRECTS] hops manually with per-hop endpoint
     * validation, POSTs treat any redirect as failure so credential
     * material in the body is never re-sent to another location.
     * Blocking; IO thread only.
     */
    private class OAuthHttp(
        private val allowIntranet: Boolean,
        private val job: Job?,
    ) {
        private val client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .apply { if (!allowIntranet) dns(McpSsrf.validatingDns) }
            .build()

        /**
         * GETs a discovery document. Returns null for any non-2xx,
         * unparsable or unreachable candidate so the caller can try the
         * next well-known location; SSRF policy violations throw instead
         * of silently falling through to another candidate.
         */
        fun getJson(url: HttpUrl): JSONObject? {
            var current = url
            var redirects = 0
            while (true) {
                validateEndpoint(current, allowIntranet, "授权元数据地址")
                    ?.let { throw McpException(it) }
                if (!allowIntranet) {
                    val hostProblem = McpSsrf.validateHost(current)
                    if (hostProblem != null) {
                        if (hostProblem == McpSsrf.BLOCKED_MESSAGE) {
                            throw McpException(hostProblem)
                        }
                        return null
                    }
                }
                val request = Request.Builder()
                    .url(current)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()
                val response = try {
                    execute(request)
                } catch (e: McpException) {
                    // Unreachable candidate: let discovery try the next
                    // location; the caller reports total failure.
                    if (e.message == McpSsrf.BLOCKED_MESSAGE) throw e
                    return null
                }
                if (response.code in REDIRECT_CODES) {
                    val location = response.location
                    if (location.isNullOrEmpty() || redirects >= MAX_REDIRECTS) {
                        return null
                    }
                    current = current.resolve(location)
                        ?.newBuilder()?.fragment(null)?.build()
                        ?: return null
                    redirects++
                    continue
                }
                if (response.code !in 200..299) return null
                return runCatching { JSONObject(response.body) }.getOrNull()
            }
        }

        fun postJson(url: HttpUrl, payload: String, actionLabel: String): HttpResponse =
            post(url, payload.toRequestBody(JSON_MEDIA_TYPE), actionLabel)

        fun postForm(url: HttpUrl, form: FormBody, actionLabel: String): HttpResponse =
            post(url, form, actionLabel)

        private fun post(
            url: HttpUrl,
            body: okhttp3.RequestBody,
            actionLabel: String,
        ): HttpResponse {
            validateEndpoint(url, allowIntranet, "授权端点地址")
                ?.let { throw McpException(it) }
            if (!allowIntranet) {
                McpSsrf.validateHost(url)?.let { throw McpException(it) }
            }
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .post(body)
                .build()
            val raw = execute(request)
            if (raw.code in REDIRECT_CODES) {
                throw McpException(
                    "${actionLabel}失败：授权服务器返回重定向（HTTP ${raw.code}），" +
                        "出于安全原因未跟随，请重新授权或改用手动令牌",
                )
            }
            val json = if (raw.code in 200..299) {
                runCatching { JSONObject(raw.body) }.getOrNull()
            } else {
                null
            }
            return HttpResponse(code = raw.code, body = raw.body, json = json)
        }

        private data class RawResponse(
            val code: Int,
            val body: String,
            val location: String?,
        )

        private fun execute(request: Request): RawResponse {
            val call = client.newCall(request)
            val cancellationHandle = job?.invokeOnCompletion { cause ->
                if (cause is CancellationException) call.cancel()
            }
            try {
                val response = try {
                    call.execute()
                } catch (e: IOException) {
                    throw McpException(ioErrorMessage(e, request.url))
                }
                try {
                    return RawResponse(
                        code = response.code,
                        body = readBodyCapped(response),
                        location = response.header("Location")?.trim(),
                    )
                } finally {
                    response.close()
                }
            } finally {
                cancellationHandle?.dispose()
            }
        }

        private fun readBodyCapped(response: okhttp3.Response): String {
            val body = response.body ?: return ""
            val bytes = try {
                body.byteStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    val out = java.io.ByteArrayOutputStream(32 * 1024)
                    while (out.size() <= MAX_BODY_BYTES) {
                        val read = input.read(
                            buffer,
                            0,
                            minOf(buffer.size, MAX_BODY_BYTES + 1 - out.size()),
                        )
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            } catch (e: IOException) {
                throw McpException(ioErrorMessage(e, response.request.url))
            }
            if (bytes.size > MAX_BODY_BYTES) {
                throw McpException("授权服务器响应过大，已中断读取")
            }
            val charsetName = body.contentType()?.parameter("charset")
            val charset = charsetName?.let {
                runCatching { java.nio.charset.Charset.forName(it) }.getOrNull()
            } ?: Charsets.UTF_8
            return String(bytes, charset)
        }

        private fun ioErrorMessage(e: IOException, url: HttpUrl): String = when {
            e is UnknownHostException &&
                e.message?.contains(McpSsrf.BLOCKED_DNS_MARKER) == true ->
                McpSsrf.BLOCKED_MESSAGE
            e is UnknownHostException ->
                "连接授权服务器失败：无法解析域名：${url.host}"
            e is SSLException ->
                "连接授权服务器失败：安全连接失败（SSL 证书或握手异常）"
            e is InterruptedIOException ->
                "授权服务器响应超时，请稍后重试"
            e is ConnectException ->
                "连接授权服务器失败：无法连接到目标地址"
            else -> "连接授权服务器失败：网络异常"
        }
    }
}
