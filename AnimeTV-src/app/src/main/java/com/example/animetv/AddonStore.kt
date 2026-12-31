package com.example.animetv

import android.content.Context
import org.json.JSONArray

object AddonStore {
    private const val PREFS = "anime_tv_addons"
    private const val KEY = "urls"
    private var context: Context? = null
    private val cache = linkedMapOf<String, Addon>()

    fun init(ctx: Context) { context = ctx.applicationContext }
    fun urls(): List<String> {
        val raw = context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getString(KEY, "[]") ?: "[]"
        val a = JSONArray(raw)
        return (0 until a.length()).map { a.optString(it) }
    }
    fun save(addon: Addon) {
        val all = urls().filterNot { it == addon.manifestUrl } + addon.manifestUrl
        val a = JSONArray()
        all.forEach(a::put)
        context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString(KEY, a.toString())?.apply()
        cache[addon.manifestUrl] = addon
    }
    fun remove(url: String) {
        val a = JSONArray()
        urls().filterNot { it == url }.forEach(a::put)
        context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString(KEY, a.toString())?.apply()
        cache.remove(url)
    }
    fun all(): List<Addon> = cache.values.toList()
    fun findById(id: String): Addon? = cache.values.firstOrNull { it.id == id }
    fun remember(addon: Addon) { cache[addon.manifestUrl] = addon }
}
