package com.siangloh.ledger.ui.compose.components

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isFinanceApp: Boolean,
    val suggestedType: String
)

/**
 * Helper for binding accounts to installed phone apps and rendering their real official app icons.
 */
object AccountAppIconHelper {
    private const val TAG = "AccountAppIconHelper"
    private const val PREFS_NAME = "account_app_bindings"
    private const val ICON_SIZE_PX = 96

    private val iconCache = LruCache<String, ImageBitmap>(64)

    var bindingVersion by mutableIntStateOf(0)
        private set

    private val financeKeywords = listOf(
        "gxbank", "gx bank", "moomoo", "futu", "maybank", "mae",
        "public bank", "mypb", "pb engage", "tng", "touch", "cimb",
        "octo", "hlb", "hong leong", "rhb", "boost", "aeon", "grab",
        "shopee", "wise", "transferwise", "bigpay", "setel", "luno",
        "webull", "stashaway", "rakuten", "ibkr", "wahed", "uob",
        "ocbc", "hsbc", "sc mobile", "standard chartered", "ambank",
        "bank islam", "alliance", "affin", "ryt", "atome", "spay",
        "alipay", "支付宝", "wechat", "微信", "weixin", "youtrip",
        "revolut", "paypal", "dbs", "posb", "truemoney", "line pay",
        "linepay", "paypay", "suica", "icoca", "k plus", "kplus",
        "promptpay", "octopus", "八达通", "payme", "gcash", "maya",
        "gopay", "ovo", "dana",
        "pay", "bank", "wallet", "invest", "trade"
    )

    private val investmentKeywords = listOf(
        "moomoo", "futu", "webull", "luno", "stashaway",
        "rakuten", "ibkr", "wahed", "invest", "trade"
    )

    private val eWalletKeywords = listOf(
        "tng", "touch", "grab", "shopee", "boost",
        "bigpay", "setel", "wise", "wallet", "atome",
        "alipay", "支付宝", "wechat", "微信", "weixin", "youtrip",
        "revolut", "paypal", "truemoney", "line pay", "linepay",
        "paypay", "suica", "icoca", "octopus", "八达通", "payme",
        "gcash", "maya", "gopay", "ovo", "dana"
    )

    fun bindAccountApp(
        context: Context,
        accountId: Int?,
        accountName: String,
        packageName: String?
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val idKey = accountId?.takeIf { it > 0 }?.let { "id_$it" }
        val normalizedName = accountName.trim().lowercase(Locale.ROOT)
        val nameKey = normalizedName.takeIf { it.isNotEmpty() }?.let { "name_$it" }
        val cleanPkg = packageName?.trim()?.takeIf { it.isNotEmpty() }

        if (cleanPkg != null) {
            if (idKey != null) editor.putString(idKey, cleanPkg)
            if (nameKey != null) editor.putString(nameKey, cleanPkg)
        } else {
            if (idKey != null) editor.remove(idKey)
            if (nameKey != null) editor.remove(nameKey)
        }
        editor.apply()
        bindingVersion++
    }

    fun getBoundPackageName(
        context: Context,
        accountId: Int?,
        accountName: String
    ): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (accountId != null && accountId > 0) {
            val byId = prefs.getString("id_$accountId", null)?.trim()
            if (!byId.isNullOrEmpty()) return byId
        }
        val normalizedName = accountName.trim().lowercase(Locale.ROOT)
        if (normalizedName.isNotEmpty()) {
            val byName = prefs.getString("name_$normalizedName", null)?.trim()
            if (!byName.isNullOrEmpty()) return byName
        }
        return null
    }

    fun getAppLabel(context: Context, packageName: String): String? {
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        } catch (e: PackageManager.NameNotFoundException) {
            Log.d(TAG, "App not found when loading label for $packageName: ${e.message}")
            null
        } catch (e: Exception) {
            Log.d(TAG, "Failed to load app label for $packageName: ${e.message}")
            null
        }
    }

    fun suggestAccountType(label: String, packageName: String): String {
        val combined = "${label.lowercase(Locale.ROOT)} ${packageName.lowercase(Locale.ROOT)}"
        return when {
            investmentKeywords.any { combined.contains(it) } -> "investment"
            eWalletKeywords.any { combined.contains(it) } -> "e_wallet"
            else -> "savings"
        }
    }

    private fun isFinanceAppMatch(label: String, packageName: String): Boolean {
        val combined = "${label.lowercase(Locale.ROOT)} ${packageName.lowercase(Locale.ROOT)}"
        return financeKeywords.any { combined.contains(it) }
    }

    @Suppress("DEPRECATION")
    suspend fun loadInstalledApps(context: Context): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        try {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = pm.queryIntentActivities(launcherIntent, 0)
            val selfPackage = context.packageName
            val seenPackages = HashSet<String>()
            val result = ArrayList<InstalledAppInfo>(resolveInfos.size)

            for (ri in resolveInfos) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == selfPackage || !seenPackages.add(pkg)) continue
                val label = try {
                    ri.loadLabel(pm)?.toString()?.trim().orEmpty()
                } catch (e: Exception) {
                    Log.d(TAG, "Failed to resolve label for $pkg: ${e.message}")
                    ""
                }.ifBlank { pkg }

                val isFinance = isFinanceAppMatch(label, pkg)
                val suggested = suggestAccountType(label, pkg)
                result.add(
                    InstalledAppInfo(
                        packageName = pkg,
                        label = label,
                        isFinanceApp = isFinance,
                        suggestedType = suggested
                    )
                )
            }

            result.sortedWith(
                compareByDescending<InstalledAppInfo> { it.isFinanceApp }
                    .thenBy { it.label.lowercase(Locale.ROOT) }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query installed apps: ${e.message}", e)
            emptyList()
        }
    }

    fun getCachedIcon(packageName: String): ImageBitmap? = synchronized(iconCache) {
        iconCache.get(packageName)
    }

    fun loadAppIconBitmap(context: Context, packageName: String): ImageBitmap? {
        if (packageName.isBlank()) return null
        getCachedIcon(packageName)?.let { return it }

        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bitmap = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, ICON_SIZE_PX, ICON_SIZE_PX)
            drawable.draw(canvas)
            val imageBitmap = bitmap.asImageBitmap()
            synchronized(iconCache) {
                iconCache.put(packageName, imageBitmap)
            }
            imageBitmap
        } catch (e: PackageManager.NameNotFoundException) {
            Log.d(TAG, "Installed app icon not found for $packageName: ${e.message}")
            null
        } catch (e: Exception) {
            Log.d(TAG, "Failed to load installed app icon for $packageName: ${e.message}")
            null
        }
    }
}

@Composable
fun rememberInstalledAppIcon(packageName: String?): ImageBitmap? {
    val context = LocalContext.current
    val state = produceState<ImageBitmap?>(
        initialValue = packageName?.let { AccountAppIconHelper.getCachedIcon(it) },
        key1 = packageName
    ) {
        val cached = packageName?.let { AccountAppIconHelper.getCachedIcon(it) }
        value = cached
        if (cached == null && !packageName.isNullOrBlank()) {
            value = withContext(Dispatchers.IO) {
                AccountAppIconHelper.loadAppIconBitmap(context, packageName)
            }
        }
    }
    return state.value
}

@Composable
fun rememberBoundAccountAppIcon(accountId: Int?, accountName: String): ImageBitmap? {
    val context = LocalContext.current
    // Observe bindingVersion so UI recomposes immediately after saving a new binding
    val version = AccountAppIconHelper.bindingVersion
    val boundPkg = if (version >= 0) {
        AccountAppIconHelper.getBoundPackageName(context, accountId, accountName)
    } else {
        null
    }
    return rememberInstalledAppIcon(boundPkg)
}
