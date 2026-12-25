package net.ryuya_dev.sleepstore

import android.content.SharedPreferences

/** ユニットテスト用のインメモリ SharedPreferences（commit / apply 呼び出し回数を追跡）。 */
internal class InMemorySharedPreferences : SharedPreferences {
    private val data = LinkedHashMap<String, Any?>()
    var commitSucceeds = true
    var throwOnCommit = false
    var commitCount: Int = 0
        private set
    var applyCount: Int = 0
        private set

    @Synchronized
    override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)

    @Synchronized
    override fun getString(key: String?, defValue: String?): String? =
        (data[key] as? String) ?: defValue

    @Synchronized
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
        @Suppress("UNCHECKED_CAST")
        return (data[key] as? Set<String>)?.toMutableSet() ?: defValues
    }

    @Synchronized
    override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue

    @Synchronized
    override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue

    @Synchronized
    override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue

    @Synchronized
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue

    @Synchronized
    override fun contains(key: String?): Boolean = data.containsKey(key)

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val updates = LinkedHashMap<String, Any?>()
        private val removals = HashSet<String>()
        private var clearAll = false

        override fun putString(key: String?, value: String?) = apply {
            if (key != null) updates[key] = value
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
            if (key != null) updates[key] = values?.toSet()
        }

        override fun putInt(key: String?, value: Int) = apply {
            if (key != null) updates[key] = value
        }

        override fun putLong(key: String?, value: Long) = apply {
            if (key != null) updates[key] = value
        }

        override fun putFloat(key: String?, value: Float) = apply {
            if (key != null) updates[key] = value
        }

        override fun putBoolean(key: String?, value: Boolean) = apply {
            if (key != null) updates[key] = value
        }

        override fun remove(key: String?) = apply {
            if (key != null) removals.add(key)
        }

        override fun clear() = apply { clearAll = true }

        override fun commit(): Boolean {
            if (throwOnCommit) error("保存失敗")
            // 実際の設定と同じく、失敗時にもプロセス内の値は変更される。
            flush(isCommit = true)
            return commitSucceeds
        }

        override fun apply() {
            flush(isCommit = false)
        }

        private fun flush(isCommit: Boolean) = synchronized(this@InMemorySharedPreferences) {
            if (clearAll) data.clear()
            for (k in removals) data.remove(k)
            for ((k, v) in updates) {
                if (v == null) data.remove(k) else data[k] = v
            }
            if (isCommit) commitCount++ else applyCount++
        }
    }

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
}
