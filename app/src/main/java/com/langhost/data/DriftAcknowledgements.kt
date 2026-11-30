package com.langhost.data
import android.content.Context
internal class DriftAcknowledgements(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("drift_acknowledgements",Context.MODE_PRIVATE)
    fun read(scope: String): Set<String> = prefs.getStringSet(scope,emptySet()).orEmpty().toSet()
    fun set(scope: String, identity: String, accepted: Boolean): Boolean {
        val keys = read(scope).toMutableSet()
        if (accepted && keys.size >= 256 && identity !in keys) return false
        if (accepted) keys.add(identity) else keys.remove(identity)
        if (accepted && !prefs.contains(scope) && prefs.all.size >= 16) return false
        return prefs.edit().let { if(keys.isEmpty()) it.remove(scope) else it.putStringSet(scope,keys) }.commit()
    }
    fun clear() = prefs.edit().clear().commit()
}
