package com.example.data.discord

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log

/** A Discord-compatible client installed on the device. */
data class DiscordClient(val packageName: String, val label: String)

/**
 * Which Discord app the SDK should bind to.
 *
 * The Social SDK resolves its target through `DiscordRpcClient.DISCORD_PACKAGES` (a static array
 * used by `resolveServiceIntent`). Mutating the first entry before the client connects is the only
 * supported way to point it at a third-party client such as `app.valanced`; the SDK caches its
 * choice on first connect, so the worker has to be restarted for a change to take effect.
 */
object DiscordClients {
    private const val TAG = "DiscordClients"
    private const val DEFAULT_PACKAGE = "com.discord"
    private const val RPC_SERVICE_ACTION = "com.discord.socialsdk.rpc.IDiscordRpcService"
    private const val RPC_SERVICE_CLASS_SUFFIX = "DiscordRpcService"

    /**
     * Clients that expose the RPC service under their own component name — `app.valenced` ships
     * `app.valenced/com.discord.socialrpc.DiscordRpcService`, so the SDK's action never resolves it
     * and it has to be found by package name instead.
     */
    private val KNOWN_THIRD_PARTY_CLIENTS = listOf("app.valenced")

    /** Every installed app that exposes the Discord RPC service, official client first. */
    fun detect(context: Context): List<DiscordClient> {
        val pm = context.packageManager
        val intent = Intent(RPC_SERVICE_ACTION)
        val resolved =
            runCatching { pm.queryIntentServices(intent, PackageManager.MATCH_ALL) }
                .getOrDefault(emptyList())
        val seen = LinkedHashSet<String>()
        val clients = mutableListOf<DiscordClient>()
        for (info in resolved) {
            val pkg = info.serviceInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue
            val label =
                runCatching {
                      pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    }
                    .getOrDefault(pkg)
            clients += DiscordClient(pkg, label)
        }
        for (pkg in KNOWN_THIRD_PARTY_CLIENTS) {
            if (pkg in seen) continue
            val hasRpcService =
                runCatching {
                      pm.getPackageInfo(pkg, PackageManager.GET_SERVICES)
                          .services
                          ?.any { it.name?.endsWith(RPC_SERVICE_CLASS_SUFFIX) == true } == true
                    }
                    .getOrDefault(false)
            if (!hasRpcService) continue
            seen += pkg
            val label =
                runCatching {
                      pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    }
                    .getOrDefault(pkg)
            clients += DiscordClient(pkg, label)
        }
        clients.sortBy { if (it.packageName == DEFAULT_PACKAGE) 0 else 1 }
        return clients
    }

    /** The package the next connection will target. */
    fun targetFor(chosen: String, detected: List<DiscordClient>): String {
        val trimmed = chosen.trim()
        if (trimmed.isNotEmpty()) return trimmed
        return detected.firstOrNull()?.packageName ?: DEFAULT_PACKAGE
    }

    /** Rewrites the SDK's package list. Must run before the client connects. */
    fun applyTarget(packageName: String): Boolean =
        runCatching {
              val field =
                  Class.forName("com.discord.socialsdk.DiscordRpcClient")
                      .getDeclaredField("DISCORD_PACKAGES")
              field.isAccessible = true
              @Suppress("UNCHECKED_CAST")
              val packages = field.get(null) as? Array<String> ?: return@runCatching false
              if (packages.isEmpty()) return@runCatching false
              packages[0] = packageName
              Log.i(TAG, "SDK target order: ${packages.joinToString()}")
              true
            }
            .onFailure { Log.w(TAG, "Could not set Discord package to $packageName", it) }
            .getOrDefault(false)
}
