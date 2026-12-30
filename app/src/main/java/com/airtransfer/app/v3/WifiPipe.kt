package com.airtransfer.app.v3

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.spec.ECGenParameterSpec
import java.security.cert.CertificateFactory
import java.util.Base64
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.*
import java.net.*
import java.security.*
import java.security.cert.X509Certificate
import java.util.UUID
import javax.net.ssl.*

internal data class LanOffer(val host: String, val port: Int, val token: UUID) {
    override fun toString() = "$host|$port|$token"

    companion object {
        fun parse(value: String): LanOffer? = runCatching {
            val fields = value.split('|')
            require(fields.size == 3)
            val bytes = fields[0].split('.').map { it.toInt().also { n -> require(n in 0..255) }.toByte() }
            require(bytes.size == 4)
            val ip = InetAddress.getByAddress(bytes.toByteArray())
            require(ip.isSiteLocalAddress && ip.hostAddress == fields[0])
            LanOffer(fields[0], fields[1].toInt().also { require(it in 1024..65535) }, UUID.fromString(fields[2]))
        }.getOrNull()
    }
}

internal fun sameSubnet(a: InetAddress, b: InetAddress, bits: Int): Boolean {
    if (a !is Inet4Address || b !is Inet4Address || bits !in 8..30) return false
    fun number(ip: InetAddress) = java.nio.ByteBuffer.wrap(ip.address).int
    return (number(a) ushr (32 - bits)) == (number(b) ushr (32 - bits))
}

// Nearby authenticates the peer and carries the one-use ticket. Only the file travels on TLS.
internal class WifiPipe(private val app: Context) : Closeable {
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var active: Socket? = null
    @Volatile private var closed = false
    private val manager get() = app.getSystemService(ConnectivityManager::class.java)
    private fun network(): Pair<android.net.Network, android.net.LinkAddress> {
        val network = manager.activeNetwork ?: throw IOException("No network")
        require(manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true)
        val link = manager.getLinkProperties(network)?.linkAddresses?.firstOrNull {
            it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 8..30
        } ?: throw IOException("No Wi-Fi route")
        return network to link
    }

    private companion object {
        const val TLS_KEY = "airxfer.transport.v1"

        @Synchronized
        fun keystore(): KeyStore {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!store.containsAlias(TLS_KEY)) {
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                    initialize(KeyGenParameterSpec.Builder(TLS_KEY, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                            KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512).build())
                }.generateKeyPair()
            }
            return store
        }
    }

    private class LocalKey : X509ExtendedKeyManager() {
        private val store = keystore()
        override fun getCertificateChain(alias: String) = arrayOf(store.getCertificate(TLS_KEY) as X509Certificate)
        override fun getPrivateKey(alias: String) = store.getKey(TLS_KEY, null) as PrivateKey
        override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?) =
            if (type == "EC") TLS_KEY else null
        override fun chooseEngineServerAlias(type: String?, issuers: Array<out Principal>?, engine: SSLEngine?) =
            if (type == "EC") TLS_KEY else null
        override fun getServerAliases(type: String?, issuers: Array<out Principal>?) = arrayOf(TLS_KEY)
        override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = null
        override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = null
    }

    // This session's authenticated Nearby channel supplies the only trusted TLS certificate.
    private fun trust(encoded: String): Array<TrustManager> {
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(Base64.getDecoder().decode(encoded).inputStream()) as X509Certificate
        cert.checkValidity()
        val anchors = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("receiver", cert)
        }
        return TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(anchors)
        }.trustManagers
    }

    fun listen(): Pair<LanOffer, String> {
        val address = network().second.address
        val key = LocalKey()
        val certificate = Base64.getEncoder().encodeToString(key.getCertificateChain(TLS_KEY)[0].encoded)
        val tls = SSLContext.getInstance("TLS").apply { init(arrayOf(key), null, null) }
        val server = tls.serverSocketFactory.createServerSocket(0, 1, address)
        listener = server
        if (closed) { server.close(); throw IOException("Closed") }
        server.soTimeout = 4500
        return LanOffer(address.hostAddress!!, server.localPort, UUID.randomUUID()) to certificate
    }

    fun accept(offer: LanOffer): InputStream {
        val socket = listener!!.accept() as SSLSocket
        active = socket
        if (closed) { socket.close(); throw IOException("Closed") }
        listener?.close()
        socket.soTimeout = 3500
        socket.startHandshake()
        val input = DataInputStream(socket.inputStream)
        require(UUID(input.readLong(), input.readLong()) == offer.token)
        socket.soTimeout = 60000
        socket.outputStream.write(1)
        socket.outputStream.flush()
        return input
    }

    fun connect(offer: LanOffer, certificate: String): OutputStream {
        val (network, link) = network()
        val target = InetAddress.getByName(offer.host)
        require(target != link.address && sameSubnet(link.address, target, link.prefixLength))
        val raw = network.socketFactory.createSocket()
        active = raw
        if (closed) { raw.close(); throw IOException("Closed") }
        raw.connect(InetSocketAddress(target, offer.port), 1600)
        raw.soTimeout = 3000
        val tls = SSLContext.getInstance("TLS").apply { init(null, trust(certificate), null) }
        val socket = tls.socketFactory.createSocket(raw, offer.host, offer.port, true) as SSLSocket
        active = socket
        socket.startHandshake()
        val out = DataOutputStream(socket.outputStream)
        out.writeLong(offer.token.mostSignificantBits)
        out.writeLong(offer.token.leastSignificantBits)
        out.flush()
        require(socket.inputStream.read() == 1)
        return out.buffered(262144)
    }

    override fun close() {
        closed = true
        runCatching { listener?.close() }
        runCatching { active?.close() }
    }
}
