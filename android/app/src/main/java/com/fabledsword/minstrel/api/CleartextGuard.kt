package com.fabledsword.minstrel.api

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Marks a request as bound for the Minstrel server, set by
 * [BaseUrlInterceptor] when it retargets the placeholder host. Those are the
 * requests that carry the session cookie and the password.
 */
object MinstrelServerRequest

/**
 * Plain `http://` to the Minstrel server is allowed only when the connection
 * actually lands on a private address.
 *
 * Cleartext stays permitted app-wide for LAN servers and UPnP
 * (network_security_config.xml), but a password or session cookie sent
 * over plain HTTP to a public address can be read by anyone on the path.
 *
 * Checked per connection, on the address the socket really reached, not on
 * the URL when it was typed: a name that resolved to the home network when it
 * was entered resolves to a public address once the phone leaves home, and
 * that is exactly when the password would go out in the clear. A network
 * interceptor runs after the connection is made and before any request byte
 * is written, so nothing is sent.
 */
class CleartextGuardInterceptor(
    // The policy is a parameter so a test can refuse loopback, the only
    // address a test server can listen on.
    private val allows: (InetAddress) -> Boolean = CleartextPolicy::allows,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.isHttps || request.tag(MinstrelServerRequest::class.java) == null) {
            return chain.proceed(request)
        }
        val address =
            chain
                .connection()
                ?.route()
                ?.socketAddress
                ?.address
        if (address != null && !allows(address)) {
            throw CleartextToPublicHostException(request.url.host)
        }
        return chain.proceed(request)
    }
}

/** The server was reached over plain HTTP at a public address, and refused. */
class CleartextToPublicHostException(
    host: String,
) : IOException("refusing plain http:// to $host: it is a public address")

/** Which addresses plain HTTP may reach: the home network, never the internet. */
object CleartextPolicy {
    private const val CGNAT_FIRST_OCTET = 100
    private const val CGNAT_SECOND_MASK = 0xC0
    private const val CGNAT_SECOND_PREFIX = 64
    private const val ULA_MASK = 0xFE
    private const val ULA_PREFIX = 0xFC
    private const val BYTE = 0xFF

    fun allows(address: InetAddress): Boolean =
        address.isLoopbackAddress ||
            address.isSiteLocalAddress ||
            // 10/8, 172.16/12, 192.168/16
            address.isLinkLocalAddress ||
            // 169.254/16, fe80::/10
            address.isAnyLocalAddress ||
            isCarrierGradeNat(address) ||
            isUniqueLocal(address)

    // 100.64/10. Tailscale and other overlay VPNs hand these out; the overlay
    // encrypts the traffic itself.
    private fun isCarrierGradeNat(address: InetAddress): Boolean {
        if (address !is Inet4Address) return false
        val b = address.address
        return (b[0].toInt() and BYTE) == CGNAT_FIRST_OCTET &&
            (b[1].toInt() and CGNAT_SECOND_MASK) == CGNAT_SECOND_PREFIX
    }

    // fc00::/7, IPv6's private range.
    private fun isUniqueLocal(address: InetAddress): Boolean =
        address is Inet6Address && (address.address[0].toInt() and ULA_MASK) == ULA_PREFIX
}
