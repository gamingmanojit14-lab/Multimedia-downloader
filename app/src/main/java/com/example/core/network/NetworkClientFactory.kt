package com.example.core.network

import com.example.core.security.UrlSecurityValidator
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

object NetworkClientFactory {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) MediaX/2.4 Chrome/126.0.0.0 Mobile Safari/537.36"

    val ssrfSafeDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            for (addr in addresses) {
                if (UrlSecurityValidator.isUnsafeAddress(addr)) {
                    throw IOException("Blocked SSRF target: '$hostname' resolved to restricted address")
                }
            }
            return addresses
        }
    }

    fun createClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .dns(ssrfSafeDns)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val host = original.url.host
                if (UrlSecurityValidator.validateSyntax(original.url.toString()) is com.example.core.security.UrlValidationResult.Invalid) {
                    throw IOException("Blocked unsafe redirect target: $host")
                }
                val req = original.newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "*/*")
                    .build()
                chain.proceed(req)
            }
            .build()
    }
}
