package com.oam.zenithmovies.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CatalogProviderInfo(
    val value: String,
    val displayName: String,
    val version: String = "",
    val iconUrl: String = "",
    val category: String = "global",
    val hasSettings: Boolean = false
)

/**
 * Manages the active catalog browsing source in Zenith:
 * - [ALL_DEFAULT] ("all_default"): Zenith's default unified TMDB + multi-provider mode.
 * - Any Vega provider value (e.g. "vega", "movieBoxWeb", "netflixMirror", "primeMirror", ...):
 *   Home, Movies, TV Shows, Search, Details, and Playback restrict strictly to that provider.
 */
object CatalogProviderManager {

    private const val TAG = "CatalogProviderManager"
    private const val PREFS_NAME = "zenith_catalog_provider_v1"
    private const val KEY_SELECTED_PROVIDER = "selected_catalog_provider"
    private const val MANIFEST_ASSET_PATH = "vega-providers/manifest.json"

    const val ALL_DEFAULT = "all_default"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _providersFlow = MutableStateFlow<List<CatalogProviderInfo>>(emptyList())
    val providersFlow: StateFlow<List<CatalogProviderInfo>> = _providersFlow.asStateFlow()

    private val _selectedProviderIdFlow = MutableStateFlow(ALL_DEFAULT)
    val selectedProviderIdFlow: StateFlow<String> = _selectedProviderIdFlow.asStateFlow()

    private val _isSingleProviderModeFlow = MutableStateFlow(false)
    val isSingleProviderModeFlow: StateFlow<Boolean> = _isSingleProviderModeFlow.asStateFlow()

    fun init(context: Context) {
        val appContext = context.applicationContext
        val localPrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = localPrefs

        val loadedProviders = runCatching {
            appContext.assets.open(MANIFEST_ASSET_PATH).bufferedReader().use { reader ->
                parseManifestJson(reader.readText())
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed loading Vega manifest asset: ${err.message}")
        }.getOrDefault(emptyList())

        _providersFlow.value = loadedProviders

        val savedId = localPrefs.getString(KEY_SELECTED_PROVIDER, ALL_DEFAULT).orEmpty().ifBlank { ALL_DEFAULT }
        val resolvedId = sanitizeSelectedId(savedId, loadedProviders)
        _selectedProviderIdFlow.value = resolvedId
        _isSingleProviderModeFlow.value = resolvedId != ALL_DEFAULT
    }

    internal fun parseManifestJson(raw: String): List<CatalogProviderInfo> {
        val array = runCatching { JsonParser.parseString(raw).asJsonArray }.getOrNull() ?: return emptyList()
        val list = ArrayList<CatalogProviderInfo>(array.size())
        val seen = HashSet<String>()
        for (elem in array) {
            if (!elem.isJsonObject) continue
            val obj = elem.asJsonObject
            val disabled = obj.get("disabled")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            if (disabled) continue
            val value = obj.get("value")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val displayName = obj.get("display_name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (value.isBlank() || displayName.isBlank() || !seen.add(value)) continue
            val version = obj.get("version")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val iconUrl = obj.get("icon")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val category = obj.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty().ifBlank { "global" }
            val hasSettings = obj.get("hasSettings")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            list.add(
                CatalogProviderInfo(
                    value = value,
                    displayName = displayName,
                    version = version,
                    iconUrl = iconUrl,
                    category = category,
                    hasSettings = hasSettings
                )
            )
        }
        return list
    }

    private fun sanitizeSelectedId(candidateId: String, providers: List<CatalogProviderInfo>): String {
        val normalized = candidateId.trim()
        if (normalized.isBlank() || normalized == ALL_DEFAULT) return ALL_DEFAULT
        return if (providers.any { it.value == normalized }) normalized else ALL_DEFAULT
    }

    fun selectProvider(providerId: String) {
        val resolved = sanitizeSelectedId(providerId, _providersFlow.value)
        _selectedProviderIdFlow.value = resolved
        _isSingleProviderModeFlow.value = resolved != ALL_DEFAULT
        prefs?.edit()?.putString(KEY_SELECTED_PROVIDER, resolved)?.apply()
        Log.i(TAG, "Active catalog source set to: $resolved")
    }

    fun getProviders(): List<CatalogProviderInfo> = _providersFlow.value

    fun getSelectedProviderId(): String = _selectedProviderIdFlow.value

    fun isSingleProviderMode(): Boolean = _selectedProviderIdFlow.value != ALL_DEFAULT

    fun getProviderInfo(providerId: String): CatalogProviderInfo? =
        _providersFlow.value.firstOrNull { it.value == providerId }

    fun getSelectedProviderDisplayName(): String {
        val id = _selectedProviderIdFlow.value
        if (id == ALL_DEFAULT) return "All Providers (Default)"
        return getProviderInfo(id)?.displayName ?: id
    }

    internal fun resetForTest(
        providers: List<CatalogProviderInfo> = emptyList(),
        selectedId: String = ALL_DEFAULT
    ) {
        prefs = null
        _providersFlow.value = providers
        val resolved = sanitizeSelectedId(selectedId, providers)
        _selectedProviderIdFlow.value = resolved
        _isSingleProviderModeFlow.value = resolved != ALL_DEFAULT
    }
}
